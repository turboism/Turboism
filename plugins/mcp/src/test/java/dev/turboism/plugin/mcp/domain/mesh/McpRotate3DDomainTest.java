package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpRotate3DDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DTargetKind;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpRotate3DDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCoversExact51Through53Only() {
        final McpRotate3DDomain domain = new McpRotate3DDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpRotate3DDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpRotate3DDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertFalse(readTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(applyTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void readAndApplyRoundTripWithStatePreconditionAndStandaloneUndoReceipt() {
        final Map<String, Rotate3D.BindingSpec> store = new LinkedHashMap<>();
        final AtomicLong revision = new AtomicLong(1L);
        final Rotate3D rotate3d = new Rotate3D() {
            @Override
            public List<Rotate3DBinding> bindings() {
                final List<Rotate3DBinding> list = new ArrayList<>();
                for (final Rotate3D.BindingSpec spec : store.values()) {
                    list.add(new Rotate3DBinding() {
                        @Override
                        public String targetId() {
                            return spec.targetId();
                        }

                        @Override
                        public Rotate3DTargetKind targetKind() {
                            return Rotate3DTargetKind.WARP_DEFORMER;
                        }

                        @Override
                        public Optional<ParameterId> xParameterId() {
                            return Optional.ofNullable(spec.xParameterId());
                        }

                        @Override
                        public Optional<ParameterId> yParameterId() {
                            return Optional.ofNullable(spec.yParameterId());
                        }

                        @Override
                        public Rotate3DConfig config() {
                            return spec.config();
                        }
                    });
                }
                return List.copyOf(list);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                store.put(binding.targetId(), binding);
                revision.incrementAndGet();
            }

            @Override
            public void removeBinding(final String targetId) {
                store.remove(targetId);
                revision.incrementAndGet();
            }
        };

        final CubismModel model = modelWithRotate3D(rotate3d);
        final McpRotate3DDomain domain = new McpRotate3DDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 = unwrap(catalog.call(McpRotate3DDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("bindingCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> applyResp = unwrap(catalog.call(
                McpRotate3DDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpRotate3DDomain.OP_APPLY_BINDING,
                        "targetId",
                        "WarpHead",
                        "xParameterId",
                        "ParamAngleX",
                        "yParameterId",
                        "ParamAngleY",
                        "config",
                        sampleConfig(),
                        "resetDepthBuffer",
                        true)));
        assertEquals(Boolean.TRUE, applyResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", applyResp.get("undoEnvelope"));
        assertEquals(1, ((Number) applyResp.get("bindingCount")).intValue());

        // Stale state rejected
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpRotate3DDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpRotate3DDomain.OP_REMOVE_BINDING,
                        "targetId",
                        "WarpHead")));
        assertEquals(Boolean.FALSE, staleResp.get("ok"));
        assertEquals("STALE_STATE", errorCode(staleResp));
        assertEquals(1, store.size());

        @SuppressWarnings("unchecked")
        final Map<String, Object> state2 = (Map<String, Object>) applyResp.get("state");
        final Map<String, Object> removeResp = unwrap(catalog.call(
                McpRotate3DDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpRotate3DDomain.OP_REMOVE_BINDING,
                        "targetId",
                        "WarpHead")));
        assertEquals(Boolean.TRUE, removeResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", removeResp.get("undoEnvelope"));
        assertEquals(0, ((Number) removeResp.get("bindingCount")).intValue());
    }

    @Test
    void rejectsInvalidInputsAndUnsupportedVersionAndPermissionDenied() {
        final Rotate3D unsupported = () -> {
            throw new UnsupportedOperationException("5.0.x unsupported");
        };
        final CubismModel model = modelWithRotate3D(unsupported);
        final McpRotate3DDomain domain = new McpRotate3DDomain(DIRECT, () -> context(model, 1L));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read50 = unwrap(catalog.call(McpRotate3DDomain.READ, Map.of()));
        assertEquals("UNAVAILABLE", errorCode(read50));

        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpRotate3DDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(1L),
                                "operation",
                                McpRotate3DDomain.OP_REMOVE_BINDING,
                                "targetId",
                                "WarpHead",
                                "extra",
                                true)));

        final Map<String, Object> removeWithConfig = unwrap(catalog.call(
                McpRotate3DDomain.APPLY,
                Map.of(
                        "expectedState",
                        stateMap(1L),
                        "operation",
                        McpRotate3DDomain.OP_REMOVE_BINDING,
                        "targetId",
                        "WarpHead",
                        "config",
                        sampleConfig())));
        assertEquals("INVALID_ARGUMENT", errorCode(removeWithConfig));

        final Rotate3D denied = () -> {
            throw new CubismPermissionException("denied");
        };
        final McpRotate3DDomain deniedDomain =
                new McpRotate3DDomain(DIRECT, () -> context(modelWithRotate3D(denied), 1L));
        assertEquals(
                "PERMISSION_DENIED", errorCode(unwrap(deniedDomain.tools().call(McpRotate3DDomain.READ, Map.of()))));
    }

    private static Map<String, Object> sampleConfig() {
        final Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("perspective", 0.5);
        cfg.put("cameraX", 0.0);
        cfg.put("cameraY", 0.0);
        cfg.put("centerX", 0.0);
        cfg.put("centerY", 0.0);
        cfg.put("zOffset", 0.1);
        cfg.put("rotationRangeX", 30.0);
        cfg.put("rotationRangeY", 30.0);
        cfg.put("rotationMethod", "YX_ORDER");
        cfg.put("depthEstimationEnabled", true);
        cfg.put("symmetryX", true);
        cfg.put("symmetryY", false);
        cfg.put("keyformScope", "ALL_KEYFORMS");
        return cfg;
    }

    private static CubismModel modelWithRotate3D(final Rotate3D rotate3d) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("rotate3d".equals(method.getName())) {
                        return rotate3d;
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
