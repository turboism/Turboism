package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoYureDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpAutoYureDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCoversExact51Through53Only() {
        final McpAutoYureDomain domain = new McpAutoYureDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpAutoYureDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpAutoYureDomain.APPLY);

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
        final Map<String, AutoYure.BindingSpec> store = new LinkedHashMap<>();
        final AtomicLong revision = new AtomicLong(1L);
        final AutoYure autoYure = new AutoYure() {
            @Override
            public List<AutoYureBinding> bindings() {
                final List<AutoYureBinding> list = new ArrayList<>();
                for (final AutoYure.BindingSpec spec : store.values()) {
                    list.add(new AutoYureBinding() {
                        @Override
                        public DeformerId deformerId() {
                            return spec.deformerId();
                        }

                        @Override
                        public ParameterId parameterId() {
                            return spec.parameterId();
                        }

                        @Override
                        public AutoYureConfig config() {
                            return spec.config();
                        }
                    });
                }
                return List.copyOf(list);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                store.put(
                        binding.deformerId().value() + ":"
                                + binding.parameterId().value(),
                        binding);
                revision.incrementAndGet();
            }

            @Override
            public void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
                store.remove(deformerId.value() + ":" + parameterId.value());
                revision.incrementAndGet();
            }
        };

        final CubismModel model = modelWithAutoYure(autoYure);
        final McpAutoYureDomain domain = new McpAutoYureDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        // 1. Read initial empty bindings + state token
        final Map<String, Object> read1 = unwrap(catalog.call(McpAutoYureDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("bindingCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        // 2. Apply binding with fresh state token
        final Map<String, Object> applyResp = unwrap(catalog.call(
                McpAutoYureDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoYureDomain.OP_APPLY_BINDING,
                        "deformerId",
                        "WarpHair",
                        "parameterId",
                        "ParamHairFront",
                        "config",
                        sampleConfig())));
        assertEquals(Boolean.TRUE, applyResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", applyResp.get("undoEnvelope"));
        assertEquals(1, ((Number) applyResp.get("bindingCount")).intValue());

        // 3. Reusing stale state1 must fail closed with STALE_STATE and zero mutations
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpAutoYureDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoYureDomain.OP_REMOVE_BINDING,
                        "deformerId",
                        "WarpHair",
                        "parameterId",
                        "ParamHairFront")));
        assertEquals(Boolean.FALSE, staleResp.get("ok"));
        assertEquals("STALE_STATE", errorCode(staleResp));
        assertEquals(1, store.size());

        // 4. Remove binding with updated state2
        @SuppressWarnings("unchecked")
        final Map<String, Object> state2 = (Map<String, Object>) applyResp.get("state");
        final Map<String, Object> removeResp = unwrap(catalog.call(
                McpAutoYureDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpAutoYureDomain.OP_REMOVE_BINDING,
                        "deformerId",
                        "WarpHair",
                        "parameterId",
                        "ParamHairFront")));
        assertEquals(Boolean.TRUE, removeResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", removeResp.get("undoEnvelope"));
        assertEquals(0, ((Number) removeResp.get("bindingCount")).intValue());
    }

    @Test
    void rejectsInvalidInputsNonFiniteNumbersAndUnsupportedVersion() {
        final AutoYure unsupported = new AutoYure() {
            @Override
            public List<AutoYureBinding> bindings() {
                throw new UnsupportedOperationException("5.0.x unsupported");
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                throw new UnsupportedOperationException("5.0.x unsupported");
            }
        };
        final CubismModel model = modelWithAutoYure(unsupported);
        final McpAutoYureDomain domain = new McpAutoYureDomain(DIRECT, () -> context(model, 1L));
        final McpToolCatalog catalog = domain.tools();

        // Fail-closed on 5.0.x read
        final Map<String, Object> read50 = unwrap(catalog.call(McpAutoYureDomain.READ, Map.of()));
        assertEquals("UNAVAILABLE", errorCode(read50));

        // Closed JSON schema rejects unknown field at catalog validation
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpAutoYureDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(1L),
                                "operation",
                                McpAutoYureDomain.OP_REMOVE_BINDING,
                                "deformerId",
                                "WarpHair",
                                "parameterId",
                                "ParamHairFront",
                                "extra",
                                true)));

        // Non-finite numeric value rejected at schema preflight before touching model
        final Map<String, Object> badDeform = Map.of(
                "scalePercentX", Double.NaN,
                "scalePercentY", 100.0,
                "expandScale", 1.0,
                "decayLevel", 0.5);
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpAutoYureDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(1L),
                                "operation",
                                McpAutoYureDomain.OP_APPLY_BINDING,
                                "deformerId",
                                "WarpHair",
                                "parameterId",
                                "ParamHairFront",
                                "config",
                                Map.of(
                                        "left",
                                        badDeform,
                                        "right",
                                        sampleDeform(),
                                        "syncLeftRight",
                                        true,
                                        "rootDirection",
                                        "TOP",
                                        "isFlip",
                                        false))));

        // Config supplied for remove_binding rejected
        final Map<String, Object> removeWithConfig = unwrap(catalog.call(
                McpAutoYureDomain.APPLY,
                Map.of(
                        "expectedState",
                        stateMap(1L),
                        "operation",
                        McpAutoYureDomain.OP_REMOVE_BINDING,
                        "deformerId",
                        "WarpHair",
                        "parameterId",
                        "ParamHairFront",
                        "config",
                        sampleConfig())));
        assertEquals("INVALID_ARGUMENT", errorCode(removeWithConfig));

        // Permission denied maps to PERMISSION_DENIED
        final AutoYure denied = new AutoYure() {
            @Override
            public List<AutoYureBinding> bindings() {
                throw new CubismPermissionException("denied");
            }
        };
        final McpAutoYureDomain deniedDomain =
                new McpAutoYureDomain(DIRECT, () -> context(modelWithAutoYure(denied), 1L));
        final Map<String, Object> deniedResp = unwrap(deniedDomain.tools().call(McpAutoYureDomain.READ, Map.of()));
        assertEquals("PERMISSION_DENIED", errorCode(deniedResp));
    }

    private static Map<String, Object> sampleDeform() {
        return Map.of(
                "scalePercentX", 100.0,
                "scalePercentY", 100.0,
                "expandScale", 1.0,
                "decayLevel", 0.5);
    }

    private static Map<String, Object> sampleConfig() {
        return Map.of(
                "left", sampleDeform(),
                "right", sampleDeform(),
                "syncLeftRight", true,
                "rootDirection", YureRootDirection.TOP.name(),
                "isFlip", false);
    }

    private static Map<String, Object> stateMap(final long revision) {
        return Map.of(
                "documentId", "doc-1",
                "modelId", "model-1",
                "historyGeneration", 1L,
                "historyRevision", revision,
                "historyDocumentBinding", "doc-bind-1",
                "historyManagerBinding", "mgr-bind-1");
    }

    private static McpStoredAuthoringDomain.Context context(final CubismModel model, final long revision) {
        return new McpStoredAuthoringDomain.Context(model, stateMap(revision));
    }

    private static CubismModel modelWithAutoYure(final AutoYure autoYure) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("autoYure".equals(method.getName())) {
                        return autoYure;
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> unwrap(final Map<String, Object> envelope) {
        final Object structured = envelope.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        final List<Map<String, Object>> content = (List<Map<String, Object>>) envelope.get("content");
        return (Map<String, Object>) Json.parseObject((String) content.get(0).get("text"));
    }

    private static String errorCode(final Map<String, Object> body) {
        return (String) body.get("error");
    }
}
