package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.DeformerContainmentViolation;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpDeformerLifecycleDomainTest {

    @Test
    void autoCreateSmartExpandReshapeOriginalShapeAndRotationParamSucceedWithReadback() {
        final Fixture f = new Fixture();

        final Map<String, Object> autoRes = f.call(
                McpDeformerLifecycleDomain.AUTO_CREATE,
                Map.of(
                        "expectedState", f.state(),
                        "assignments", List.of(Map.of("artMeshId", "ArtMesh1", "slot", "FACE"))));
        assertEquals(true, autoRes.get("ok"), autoRes.toString());
        assertEquals(1, autoRes.get("createdCount"));
        assertEquals(List.of(Map.of("slot", "FACE", "deformerId", "D_FACE")), autoRes.get("createdDeformers"));

        final Map<String, Object> expandRes = f.call(
                McpDeformerLifecycleDomain.SMART_EXPAND, Map.of("expectedState", f.state(), "deformerId", "Warp1"));
        assertEquals(true, expandRes.get("ok"), expandRes.toString());
        assertTrue(f.smartExpanded.get());

        final Map<String, Object> reshapeRes = f.call(
                McpDeformerLifecycleDomain.RESHAPE,
                Map.of("expectedState", f.state(), "deformerId", "Warp1", "editLevel", 2));
        assertEquals(true, reshapeRes.get("ok"), reshapeRes.toString());
        assertEquals(2, f.lastEditLevel.get());

        final Map<String, Object> inspectRes = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE, Map.of("operation", "inspect", "deformerId", "Warp1"));
        assertEquals(true, inspectRes.get("ok"), inspectRes.toString());
        assertEquals(true, inspectRes.get("hasOriginalShape"));

        final Map<String, Object> restoreRes = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of("expectedState", f.state(), "operation", "restore", "deformerId", "Warp1"));
        assertEquals(true, restoreRes.get("ok"), restoreRes.toString());
        assertEquals("restore", f.lastOriginalShapeOp.get());

        final Map<String, Object> rotRes = f.call(
                McpDeformerLifecycleDomain.ADD_ROTATION_PARAMETER,
                Map.of(
                        "expectedState", f.state(),
                        "deformerId", "Rot1",
                        "parameterName", "Head Tilt",
                        "parameterId", "ParamHeadTilt",
                        "maxAngle", 30.0));
        assertEquals(true, rotRes.get("ok"), rotRes.toString());
        assertEquals("ParamHeadTilt", rotRes.get("parameterId"));
    }

    @Test
    void validateContainmentReturnsEvaluatedReportsForSingleAndAllWarps() {
        final Fixture f = new Fixture();
        final Map<String, Object> allRes = f.call(McpDeformerLifecycleDomain.VALIDATE_CONTAINMENT, Map.of());
        assertEquals(true, allRes.get("ok"), allRes.toString());
        assertEquals(false, allRes.get("valid"));
        assertEquals(1, allRes.get("totalViolations"));
        assertEquals("FINDINGS", allRes.get("verdict"));

        final Map<String, Object> oneRes =
                f.call(McpDeformerLifecycleDomain.VALIDATE_CONTAINMENT, Map.of("deformerId", "Warp1"));
        assertEquals(true, oneRes.get("ok"), oneRes.toString());
        assertEquals(1, oneRes.get("checkedDeformerCount"));
        assertEquals("FINDINGS", oneRes.get("verdict"));
    }

    @Test
    void staleExpectedStateAndUnsupportedVersionFailClosed() {
        final Fixture f = new Fixture();
        final Map<String, Object> stale = new LinkedHashMap<>(f.state());
        stale.put("historyRevision", 99L);
        final Map<String, Object> staleRes =
                f.call(McpDeformerLifecycleDomain.SMART_EXPAND, Map.of("expectedState", stale, "deformerId", "Warp1"));
        assertEquals(false, staleRes.get("ok"));
        assertEquals("STALE_STATE", staleRes.get("error"));
        assertFalse(f.smartExpanded.get());

        f.unsupported = true;
        final Map<String, Object> unavailRes = f.call(
                McpDeformerLifecycleDomain.SMART_EXPAND, Map.of("expectedState", f.state(), "deformerId", "Warp1"));
        assertEquals(false, unavailRes.get("ok"));
        assertEquals("UNAVAILABLE", unavailRes.get("error"));

        final Map<String, Object> origUnavail = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE, Map.of("operation", "inspect", "deformerId", "Warp1"));
        assertEquals(false, origUnavail.get("ok"));
        assertEquals("UNAVAILABLE", origUnavail.get("error"));
    }

    @Test
    void deleteAndReflectSucceedsWithStructuredReadbackAndFailsClosedOnStaleState() {
        final Fixture f = new Fixture();
        final Map<String, Object> stale = new LinkedHashMap<>(f.state());
        stale.put("historyRevision", 42L);
        final Map<String, Object> staleRes = f.call(
                McpDeformerLifecycleDomain.DELETE_AND_REFLECT, Map.of("expectedState", stale, "deformerId", "Warp1"));
        assertEquals(false, staleRes.get("ok"));
        assertEquals("STALE_STATE", staleRes.get("error"));
        assertFalse(f.deletedAndReflected.get());

        final Map<String, Object> res = f.call(
                McpDeformerLifecycleDomain.DELETE_AND_REFLECT,
                Map.of("expectedState", f.state(), "deformerId", "Warp1"));
        assertEquals(true, res.get("ok"), res.toString());
        assertTrue(f.deletedAndReflected.get());
        assertEquals("Warp1", res.get("deformerId"));
        assertEquals(1, res.get("affectedChildCount"));
        assertEquals(List.of(Map.of("kind", "art_mesh", "id", "ArtMesh1")), res.get("affectedChildren"));
        assertEquals(1, res.get("reflectedParameterCount"));
        assertEquals(List.of("ParamAngleX"), res.get("reflectedParameters"));
        assertEquals("STANDALONE_NATIVE_UNDO", res.get("undoEnvelope"));
    }

    private static final class Fixture {
        final AtomicBoolean smartExpanded = new AtomicBoolean();
        final AtomicBoolean deletedAndReflected = new AtomicBoolean();
        final AtomicInteger lastEditLevel = new AtomicInteger();
        final AtomicReference<String> lastOriginalShapeOp = new AtomicReference<>();
        boolean unsupported;

        final DeformerContainmentReport report = new DeformerContainmentReport(
                new DeformerId("Warp1"),
                1,
                4,
                1,
                List.of(new DeformerContainmentViolation(
                        new DeformerId("Warp1"),
                        "art_mesh",
                        "ArtMesh1",
                        2,
                        new dev.turboism.sdk.cubism.model.Point2(12.5f, 0.0f),
                        12.5)));

        public final Map<String, Object> binding = new LinkedHashMap<>(Map.of(
                "documentId", "doc-1",
                "modelId", "model-1",
                "historyDocumentBinding", "hd-1",
                "historyManagerBinding", "hm-1",
                "historyGeneration", 1L,
                "historyRevision", 1L));

        final WarpDeformer warp = proxy(WarpDeformer.class, (name, args) -> switch (name) {
            case "id" -> new DeformerId("Warp1");
            case "smartExpand" -> {
                if (unsupported) throw new UnsupportedOperationException("5.3+ only");
                smartExpanded.set(true);
                yield null;
            }
            case "reshape" -> {
                lastEditLevel.set((Integer) args[0]);
                yield null;
            }
            case "hasOriginalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                yield true;
            }
            case "restoreOriginalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                lastOriginalShapeOp.set("restore");
                yield null;
            }
            case "updateOriginalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                lastOriginalShapeOp.set("update");
                yield null;
            }
            case "deleteOriginalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                lastOriginalShapeOp.set("delete");
                yield null;
            }
            case "deleteAndReflectToChildren" -> {
                if (unsupported) throw new UnsupportedOperationException("unavailable");
                deletedAndReflected.set(true);
                yield new DeformerDeleteAndReflectResult(
                        new DeformerId("Warp1"),
                        List.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh1")),
                        List.of(new ParameterId("ParamAngleX")));
            }
            case "validateContainment" -> report;
            default -> throw new AssertionError("Unexpected WarpDeformer call: " + name);
        });

        final RotationDeformer rotation = proxy(RotationDeformer.class, (name, args) -> switch (name) {
            case "id" -> new DeformerId("Rot1");
            case "addRotationParameter" -> (ParameterId) args[1];
            default -> throw new AssertionError("Unexpected RotationDeformer call: " + name);
        });

        final Deformers deformers = proxy(Deformers.class, (name, args) -> switch (name) {
            case "find" -> {
                final DeformerId id = (DeformerId) args[0];
                if ("Warp1".equals(id.value())) yield warp;
                if ("Rot1".equals(id.value())) yield rotation;
                throw new java.util.NoSuchElementException(id.value());
            }
            case "autoCreate" -> {
                if (unsupported) throw new UnsupportedOperationException("5.1+ only");
                @SuppressWarnings("unchecked")
                final Map<ArtMeshId, AutoDeformerSlot> req = (Map<ArtMeshId, AutoDeformerSlot>) args[0];
                final Map<AutoDeformerSlot, DeformerId> created = new LinkedHashMap<>();
                req.values().forEach(slot -> created.put(slot, new DeformerId("D_" + slot.name())));
                yield new AutoCreateDeformersResult(created);
            }
            case "validateContainment" -> List.of(report);
            default -> throw new AssertionError("Unexpected Deformers call: " + name);
        });

        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "deformers" -> deformers;
            default -> throw new AssertionError("Unexpected CubismModel call: " + name);
        });

        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpToolCatalog tools = new McpDeformerLifecycleDomain(
                        execution, () -> new McpStoredAuthoringDomain.Context(model, Map.copyOf(binding)))
                .tools();

        Map<String, Object> state() {
            return Map.copyOf(binding);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String tool, final Map<String, Object> args) {
            return (Map<String, Object>) tools.call(tool, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(
            final Class<T> type, final java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> handler.apply(m.getName(), a));
    }
}
