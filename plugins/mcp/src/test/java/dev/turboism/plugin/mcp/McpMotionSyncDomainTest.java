package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpMotionSyncDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
    private static final UserFileAccessService NOOP_FILES = UserFileAccessService.unavailable();

    @Test
    void versionSupportCoversExact51Through53WithRuntimeVerifiedUndo() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpMotionSyncDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpMotionSyncDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertFalse(readTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(applyTool.versionSupport().supportedVersions().contains("5.0.06"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.1.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertEquals(2, applyTool.versionSupport().operations().size());
        for (final var op : applyTool.versionSupport().operations()) {
            assertEquals(McpVersionSupport.UndoVerification.RUNTIME_VERIFIED, op.undoVerification());
        }
    }

    @Test
    void readAndReplaceRoundTripRejectsStaleState() {
        final AtomicReference<List<MotionSyncSettings.Setting>> store = new AtomicReference<>(List.of());
        final AtomicLong revision = new AtomicLong(1L);
        final CubismModel model = modelBackedBy(store, revision, null);
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final var domain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 = unwrap(catalog.call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("settingCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> settingInput = Map.of(
                "id",
                "Default",
                "name",
                "Default Mouth",
                "postProcessing",
                Map.of("blendPercentage", 50.0, "smoothAmount", 2, "sampleRate", 44100.0),
                "mapping",
                Map.of(
                        "syncType",
                        "CRI",
                        "useCase",
                        "MOUTH",
                        "cubismParameters",
                        List.of(Map.of(
                                "parameterId",
                                "ParamMouthOpenY",
                                "name",
                                "Mouth Open",
                                "min",
                                0.0,
                                "max",
                                1.0,
                                "damper",
                                0.5,
                                "smooth",
                                1)),
                        "audioParameters",
                        List.of(Map.of("audioId", "MouthOpen", "name", "Mouth Open", "scale", 1.0, "enabled", true)),
                        "mappingItems",
                        List.of(Map.of(
                                "audioId",
                                "MouthOpen",
                                "type",
                                "SHAPE",
                                "details",
                                List.of(Map.of(
                                        "parameterId", "ParamMouthOpenY", "audioId", "MouthOpen", "target", 1.0))))));

        final Map<String, Object> replaceResp = unwrap(catalog.call(
                McpMotionSyncDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpMotionSyncDomain.OP_REPLACE,
                        "settings",
                        List.of(settingInput))));
        assertEquals(Boolean.TRUE, replaceResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", replaceResp.get("undoEnvelope"));
        assertEquals(1, ((Number) replaceResp.get("settingCount")).intValue());

        // Stale state must fail closed with STALE_STATE
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpMotionSyncDomain.APPLY,
                Map.of("expectedState", state1, "operation", McpMotionSyncDomain.OP_REPLACE, "settings", List.of())));
        assertEquals(Boolean.FALSE, staleResp.get("ok"));
        assertEquals("STALE_STATE", staleResp.get("error"));
        assertEquals(1, store.get().size());
    }

    @Test
    void mapsUnsupportedAndPermissionDenied() {
        final var grants = new McpFileGrantDomain(NOOP_FILES, DIRECT);
        final CubismModel unsupported = modelBackedBy(
                new AtomicReference<>(List.of()), new AtomicLong(1L), new UnsupportedOperationException("5.0"));
        final var unsupportedDomain =
                new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(unsupported, 1L));
        final Map<String, Object> resp = unwrap(unsupportedDomain.tools().call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, resp.get("ok"));
        assertEquals("UNSUPPORTED", resp.get("error"));

        final CubismModel denied = modelBackedBy(
                new AtomicReference<>(List.of()), new AtomicLong(1L), new CubismPermissionException("denied"));
        final var deniedDomain = new McpMotionSyncDomain(NOOP_FILES, grants, DIRECT, () -> context(denied, 1L));
        final Map<String, Object> deniedResp = unwrap(deniedDomain.tools().call(McpMotionSyncDomain.READ, Map.of()));
        assertEquals(Boolean.FALSE, deniedResp.get("ok"));
        assertEquals("PERMISSION_DENIED", deniedResp.get("error"));
    }

    private static CubismModel modelBackedBy(
            final AtomicReference<List<MotionSyncSettings.Setting>> store,
            final AtomicLong revision,
            final RuntimeException failure) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("motionSyncSettings".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var current = store.get();
                        return (MotionSyncSettings) () -> current;
                    }
                    if ("replaceMotionSyncSettings".equals(method.getName())) {
                        if (failure != null) throw failure;
                        final var spec = (MotionSyncSettings.DocumentSpec) args[0];
                        store.set(spec.settings());
                        revision.incrementAndGet();
                        return (MotionSyncSettings) spec::settings;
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
