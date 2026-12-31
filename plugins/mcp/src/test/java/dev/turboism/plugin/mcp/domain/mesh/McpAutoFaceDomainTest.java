package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerDivisions;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRegion;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFaceMotionSliderAdjustmentRequest;
import dev.turboism.sdk.cubism.model.AutoFaceMotionSliderRange;
import dev.turboism.sdk.cubism.model.AutoFaceMotionSliderState;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test
    @SuppressWarnings("unchecked")
    void supportsDivisionOverridesAndMotionSliderAdjustmentsWithStrictValidation() {
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicBoolean sessionActive = new AtomicBoolean(false);
        final AtomicReference<AutoFaceDeformerRequest> lastDeformerReq = new AtomicReference<>();
        final EnumMap<AutoFaceMotionRegion, Integer> xValues = new EnumMap<>(AutoFaceMotionRegion.class);
        final EnumMap<AutoFaceMotionRegion, Integer> yValues = new EnumMap<>(AutoFaceMotionRegion.class);
        for (final AutoFaceMotionRegion region : AutoFaceMotionRegion.values()) {
            xValues.put(region, 10);
            yValues.put(region, 10);
        }

        final AutoFace autoFace = new AutoFace() {
            @Override
            public AutoFaceModelStatus modelStatus() {
                return new AutoFaceModelStatus(true, true, true, List.of(), "All local ONNX models present");
            }

            @Override
            public void generateDeformers(final AutoFaceDeformerRequest request) {
                lastDeformerReq.set(request);
                revision.incrementAndGet();
            }

            @Override
            public void generateMotion(final AutoFaceMotionRequest request) {
                sessionActive.set(true);
                revision.incrementAndGet();
            }

            @Override
            public AutoFaceMotionSliderState motionSliders() {
                return new AutoFaceMotionSliderState(
                        sessionActive.get(),
                        new AutoFaceMotionSliderRange(0, 25),
                        Map.copyOf(xValues),
                        Map.copyOf(yValues));
            }

            @Override
            public AutoFaceMotionSliderState adjustMotionSliders(
                    final AutoFaceMotionSliderAdjustmentRequest request) {
                if (!sessionActive.get()) {
                    throw new IllegalStateException("No active Auto Facial Motion slider session");
                }
                xValues.putAll(request.xIntensities());
                yValues.putAll(request.yIntensities());
                revision.incrementAndGet();
                return motionSliders();
            }
        };

        final CubismModel model = modelWithAutoFace(autoFace);
        final McpAutoFaceDomain domain = new McpAutoFaceDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        // 1. Status includes motionSliders with sessionActive = false
        final Map<String, Object> status1 = unwrap(catalog.call(McpAutoFaceDomain.STATUS, Map.of()));
        assertEquals(Boolean.TRUE, status1.get("ok"));
        final Map<String, Object> sliders1 = (Map<String, Object>) status1.get("motionSliders");
        assertNotNull(sliders1);
        assertEquals(Boolean.FALSE, sliders1.get("sessionActive"));
        assertEquals(Map.of("min", 0, "max", 25), sliders1.get("range"));
        final Map<String, Object> state1 = (Map<String, Object>) status1.get("state");

        // 2. adjust_motion_sliders rejected when no session is active
        final Map<String, Object> noSessionResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoFaceDomain.OP_ADJUST_MOTION_SLIDERS,
                        "xIntensities",
                        Map.of("FACE", 15))));
        assertEquals("WRITE_FAILED", errorCode(noSessionResp));

        // 3. generate_deformers with valid divisionOverrides
        final Map<String, Object> defResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_DEFORMERS,
                        "partAssignments",
                        Map.of("FACE", "PartFace", "MOUTH", "PartMouth"),
                        "divisionOverrides",
                        Map.of(
                                "FACE",
                                Map.of("bezierX", 4, "bezierY", 5, "conversionX", 6, "conversionY", 7)))));
        assertEquals(Boolean.TRUE, defResp.get("ok"));
        assertEquals(
                new AutoFaceDeformerDivisions(4, 5, 6, 7),
                lastDeformerReq.get().divisionOverrides().get(AutoFacePartSlot.FACE));
        final Map<String, Object> state2 = (Map<String, Object>) defResp.get("state");

        // 4. Out-of-range divisionOverrides rejected by inputSchema preflight; unassigned slot rejected as INVALID_ARGUMENT
        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> catalog.call(
                        McpAutoFaceDomain.APPLY,
                        Map.of(
                                "expectedState",
                                state2,
                                "operation",
                                McpAutoFaceDomain.OP_GENERATE_DEFORMERS,
                                "partAssignments",
                                Map.of("FACE", "PartFace"),
                                "divisionOverrides",
                                Map.of(
                                        "FACE",
                                        Map.of("bezierX", 1, "bezierY", 2, "conversionX", 2, "conversionY", 2)))));
        final Map<String, Object> unassignedDivResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpAutoFaceDomain.OP_GENERATE_DEFORMERS,
                        "partAssignments",
                        Map.of("FACE", "PartFace"),
                        "divisionOverrides",
                        Map.of(
                                "MOUTH",
                                Map.of("bezierX", 2, "bezierY", 2, "conversionX", 3, "conversionY", 2)))));
        assertEquals("INVALID_ARGUMENT", errorCode(unassignedDivResp));

        // 5. generate_motion activates session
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
                        "ParamAngleY")));
        assertEquals(Boolean.TRUE, motionResp.get("ok"));
        final Map<String, Object> sliders2 = (Map<String, Object>) motionResp.get("motionSliders");
        assertEquals(Boolean.TRUE, sliders2.get("sessionActive"));
        final Map<String, Object> state3 = (Map<String, Object>) motionResp.get("state");

        // 6. adjust_motion_sliders succeeds and reflects updated intensities
        final Map<String, Object> adjustResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state3,
                        "operation",
                        McpAutoFaceDomain.OP_ADJUST_MOTION_SLIDERS,
                        "xIntensities",
                        Map.of("FACE", 18, "NOSE_PLUS", 25),
                        "yIntensities",
                        Map.of("EYE", 0))));
        assertEquals(Boolean.TRUE, adjustResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", adjustResp.get("undoEnvelope"));
        final Map<String, Object> sliders3 = (Map<String, Object>) adjustResp.get("motionSliders");
        assertEquals(18, ((Map<String, Object>) sliders3.get("xIntensities")).get("FACE"));
        assertEquals(25, ((Map<String, Object>) sliders3.get("xIntensities")).get("NOSE_PLUS"));
        assertEquals(0, ((Map<String, Object>) sliders3.get("yIntensities")).get("EYE"));
        final Map<String, Object> state4 = (Map<String, Object>) adjustResp.get("state");

        // 7. Out-of-range slider intensity rejected by inputSchema preflight; empty adjustment rejected as INVALID_ARGUMENT
        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> catalog.call(
                        McpAutoFaceDomain.APPLY,
                        Map.of(
                                "expectedState",
                                state4,
                                "operation",
                                McpAutoFaceDomain.OP_ADJUST_MOTION_SLIDERS,
                                "xIntensities",
                                Map.of("FACE", 26))));
        final Map<String, Object> emptySliderResp = unwrap(catalog.call(
                McpAutoFaceDomain.APPLY,
                Map.of(
                        "expectedState",
                        state4,
                        "operation",
                        McpAutoFaceDomain.OP_ADJUST_MOTION_SLIDERS)));
        assertEquals("INVALID_ARGUMENT", errorCode(emptySliderResp));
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
