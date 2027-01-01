package dev.turboism.plugin.mcp.domain.session.parameter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpEffectParameterGroupsDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCovers50Through53WithRuntimeVerifiedUndo() {
        final var domain = new McpEffectParameterGroupsDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpEffectParameterGroupsDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpEffectParameterGroupsDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertEquals(
                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                applyTool.versionSupport().operations().get(0).undoVerification());
    }

    @Test
    void readAndApplyRoundTripRejectsStaleStateAndReturnsFreshToken() {
        final AtomicReference<EffectParameterGroups.DocumentSpec> store =
                new AtomicReference<>(new EffectParameterGroups.DocumentSpec(List.of(), List.of()));
        final AtomicLong revision = new AtomicLong(1L);
        final CubismModel model = modelBackedBy(store, revision, null);
        final var domain = new McpEffectParameterGroupsDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 = unwrap(catalog.call(McpEffectParameterGroupsDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(List.of(), read1.get("eyeBlinkParameterIds"));
        assertEquals(List.of(), read1.get("lipSyncParameterIds"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> applyResp = unwrap(catalog.call(
                McpEffectParameterGroupsDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "eyeBlinkParameterIds",
                        List.of("ParamEyeLOpen", "ParamEyeROpen"),
                        "lipSyncParameterIds",
                        List.of("ParamMouthOpenY"))));
        assertEquals(Boolean.TRUE, applyResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", applyResp.get("undoEnvelope"));
        assertEquals(List.of("ParamEyeLOpen", "ParamEyeROpen"), applyResp.get("eyeBlinkParameterIds"));
        assertEquals(List.of("ParamMouthOpenY"), applyResp.get("lipSyncParameterIds"));

        // Stale state must fail closed with STALE_STATE and zero mutation
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpEffectParameterGroupsDomain.APPLY,
                Map.of("expectedState", state1, "eyeBlinkParameterIds", List.of(), "lipSyncParameterIds", List.of())));
        assertEquals(Boolean.FALSE, staleResp.get("ok"));
        assertEquals("STALE_STATE", staleResp.get("error"));
        assertEquals(2, store.get().eyeBlinkParameterIds().size());
    }

    @Test
    void mapsPermissionDeniedAndUnsupportedErrors() {
        final CubismModel denied =
                modelBackedBy(new AtomicReference<>(), new AtomicLong(1L), new CubismPermissionException("denied"));
        final var deniedDomain = new McpEffectParameterGroupsDomain(DIRECT, () -> context(denied, 1L));
        final Map<String, Object> deniedResp =
                unwrap(deniedDomain.tools().call(McpEffectParameterGroupsDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, deniedResp.get("ok"));
        assertEquals("PERMISSION_DENIED", deniedResp.get("error"));

        final CubismModel unsupported =
                modelBackedBy(new AtomicReference<>(), new AtomicLong(1L), new UnsupportedOperationException("no"));
        final var unsupportedDomain = new McpEffectParameterGroupsDomain(DIRECT, () -> context(unsupported, 1L));
        final Map<String, Object> unsupportedResp =
                unwrap(unsupportedDomain.tools().call(McpEffectParameterGroupsDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, unsupportedResp.get("ok"));
        assertEquals("UNSUPPORTED", unsupportedResp.get("error"));
    }

    private static CubismModel modelBackedBy(
            final AtomicReference<EffectParameterGroups.DocumentSpec> store,
            final AtomicLong revision,
            final RuntimeException failure) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("effectParameterGroups".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var spec = store.get();
                        return new EffectParameterGroups() {
                            @Override
                            public List<ParameterId> eyeBlinkParameterIds() {
                                return spec.eyeBlinkParameterIds();
                            }

                            @Override
                            public List<ParameterId> lipSyncParameterIds() {
                                return spec.lipSyncParameterIds();
                            }
                        };
                    }
                    if ("replaceEffectParameterGroups".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var spec = (EffectParameterGroups.DocumentSpec) args[0];
                        store.set(spec);
                        revision.incrementAndGet();
                        return new EffectParameterGroups() {
                            @Override
                            public List<ParameterId> eyeBlinkParameterIds() {
                                return spec.eyeBlinkParameterIds();
                            }

                            @Override
                            public List<ParameterId> lipSyncParameterIds() {
                                return spec.lipSyncParameterIds();
                            }
                        };
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static McpStoredAuthoringDomain.Context context(final CubismModel model, final long revision) {
        final Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("documentId", "doc-1");
        binding.put("modelId", "model-1");
        binding.put("historyGeneration", 1L);
        binding.put("historyRevision", revision);
        return new McpStoredAuthoringDomain.Context(model, binding);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> unwrap(final Map<String, Object> result) {
        final Object structured = result.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        final List<Map<String, Object>> content = (List<Map<String, Object>>) result.get("content");
        return (Map<String, Object>) Json.parseObject((String) content.get(0).get("text"));
    }
}
