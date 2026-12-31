package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoFaceDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpAutoFaceDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCoversExact50Through53() {
        final McpAutoFaceDomain domain = new McpAutoFaceDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool statusTool = catalog.registration(McpAutoFaceDomain.STATUS);
        final McpRegisteredTool applyTool = catalog.registration(McpAutoFaceDomain.APPLY);

        assertEquals(McpOperationEffect.READ, statusTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertTrue(statusTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(statusTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void statusAndApplyRoundTripWithStatePreconditionAndStandaloneUndo() {
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicInteger deformerCalls = new AtomicInteger();
        final AtomicInteger motionCalls = new AtomicInteger();

        final AutoFace autoFace = new AutoFace() {
            @Override
            public AutoFaceModelStatus modelStatus() {
                return new AutoFaceModelStatus(true, true, true, List.of(), "All local ONNX models present");
            }

            @Override
            public void generateDeformers(final AutoFaceDeformerRequest request) {
                deformerCalls.incrementAndGet();
                revision.incrementAndGet();
            }

            @Override
            public void generateMotion(final AutoFaceMotionRequest request) {
                motionCalls.incrementAndGet();
                revision.incrementAndGet();
            }
        };

        final CubismModel model = modelWithAutoFace(autoFace);
        final McpAutoFaceDomain domain = new McpAutoFaceDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> status1 = unwrap(catalog.call(McpAutoFaceDomain.STATUS, Map.of()));
        assertEquals(Boolean.TRUE, status1.get("ok"));
        assertEquals(Boolean.TRUE, status1.get("ready"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) status1.get("state");
        assertNotNull(state1);

        final Map<String, Object> deformerResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_DEFORMERS,
                        "partAssignments",
                        Map.of("FACE", "PartFace", "LEFT_EYE", "PartEyeL"))));
        assertEquals(Boolean.TRUE, deformerResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", deformerResp.get("undoEnvelope"));
        assertEquals(1, deformerCalls.get());

        // Stale state rejected
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_MOTION,
                        "deformerAssignments",
                        Map.of("FACE", "WarpFace"),
                        "xParameterId",
                        "ParamAngleX",
                        "yParameterId",
                        "ParamAngleY")));
        assertEquals("STALE_STATE", errorCode(staleResp));
        assertEquals(0, motionCalls.get());

        @SuppressWarnings("unchecked")
        final Map<String, Object> state2 = (Map<String, Object>) deformerResp.get("state");
        final Map<String, Object> motionResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_MOTION,
                        "deformerAssignments",
                        Map.of("FACE", "WarpFace"),
                        "xParameterId",
                        "ParamAngleX",
                        "yParameterId",
                        "ParamAngleY",
                        "generateFourCorners",
                        true)));
        assertEquals(Boolean.TRUE, motionResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", motionResp.get("undoEnvelope"));
        assertEquals(1, motionCalls.get());
    }

    @Test
    void reportsMissingOnnxModelsCleanlyWithoutThrowingAndRejectsEyeballInMotion() {
        final AutoFace missingModels = new AutoFace() {
            @Override
            public AutoFaceModelStatus modelStatus() {
                return new AutoFaceModelStatus(
                        false,
                        false,
                        false,
                        List.of("data/AI/face_deformer_xy.onnx", "data/AI/face_deformer_4corner.onnx"),
                        "Missing local ONNX models");
            }

            @Override
            public void generateMotion(final AutoFaceMotionRequest request) {
                throw new IllegalStateException("Auto Facial Motion ONNX model is missing locally");
            }
        };
        final CubismModel model = modelWithAutoFace(missingModels);
        final McpAutoFaceDomain domain = new McpAutoFaceDomain(DIRECT, () -> context(model, 1L));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> status = unwrap(catalog.call(McpAutoFaceDomain.STATUS, Map.of()));
        assertEquals(Boolean.TRUE, status.get("ok"));
        assertFalse((Boolean) status.get("ready"));

        final Map<String, Object> missingResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        stateMap(1L),
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_MOTION,
                        "deformerAssignments",
                        Map.of("FACE", "WarpFace"),
                        "xParameterId",
                        "ParamAngleX",
                        "yParameterId",
                        "ParamAngleY")));
        assertEquals("MODEL_FILES_MISSING", errorCode(missingResp));

        final Map<String, Object> eyeballResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        stateMap(1L),
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_MOTION,
                        "deformerAssignments",
                        Map.of("LEFT_EYE_BALL", "WarpEyeBallL"),
                        "xParameterId",
                        "ParamAngleX",
                        "yParameterId",
                        "ParamAngleY")));
        assertEquals("INVALID_ARGUMENT", errorCode(eyeballResp));

        final AutoFace denied = () -> {
            throw new CubismPermissionException("denied");
        };
        final McpAutoFaceDomain deniedDomain =
                new McpAutoFaceDomain(DIRECT, () -> context(modelWithAutoFace(denied), 1L));
        assertEquals(
                "PERMISSION_DENIED", errorCode(unwrap(deniedDomain.tools().call(McpAutoFaceDomain.STATUS, Map.of()))));
    }

    private static CubismModel modelWithAutoFace(final AutoFace autoFace) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("autoFace".equals(method.getName())) {
                        return autoFace;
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
