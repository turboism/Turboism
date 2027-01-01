package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpDeformerLifecycleDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer.OriginalShape;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.DeformerContainmentViolation;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
        @SuppressWarnings("unchecked")
        final Map<String, Object> warpSnapshot = (Map<String, Object>) inspectRes.get("originalShape");
        assertEquals("warp", warpSnapshot.get("kind"));
        assertEquals("DEFORMER_CREATED", warpSnapshot.get("creationMethod"));
        assertEquals(true, warpSnapshot.get("autoRefreshAvailable"));
        assertEquals(true, warpSnapshot.get("available"));
        assertEquals(2, warpSnapshot.get("col"));
        assertEquals(3, warpSnapshot.get("row"));
        assertEquals(2, ((List<?>) warpSnapshot.get("positions")).size());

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

    @Test
    void originalShapeInspectRotationAbsentSetAutoRefreshAndLockAutoRefreshWorkWithGuards() {
        final Fixture f = new Fixture();

        // Inspect rotation deformer snapshot.
        final Map<String, Object> rotInspect =
                f.call(McpDeformerLifecycleDomain.ORIGINAL_SHAPE, Map.of("operation", "inspect", "deformerId", "Rot1"));
        assertEquals(true, rotInspect.get("ok"), rotInspect.toString());
        assertEquals(true, rotInspect.get("hasOriginalShape"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> rotSnap = (Map<String, Object>) rotInspect.get("originalShape");
        assertEquals("rotation", rotSnap.get("kind"));
        assertEquals("MANUAL", rotSnap.get("creationMethod"));
        assertEquals(true, rotSnap.get("autoRefreshAvailable"));
        assertEquals(true, rotSnap.get("available"));
        assertEquals(10.0f, rotSnap.get("baseAngle"));
        assertEquals(45.0f, rotSnap.get("globalAngle"));
        assertEquals(1.5f, rotSnap.get("globalScale"));
        assertEquals(12.5f, rotSnap.get("circleRadiusTimesScale"));
        assertEquals(20.0f, rotSnap.get("handleLength"));
        assertEquals(true, rotSnap.get("reflectX"));
        assertEquals(false, rotSnap.get("reflectY"));

        // set_auto_refresh -> false, with post-write readback.
        final Map<String, Object> setFalse = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of(
                        "expectedState",
                        f.state(),
                        "operation",
                        "set_auto_refresh",
                        "deformerId",
                        "Warp1",
                        "autoRefreshAvailable",
                        false));
        assertEquals(true, setFalse.get("ok"), setFalse.toString());
        assertEquals("set_auto_refresh", f.lastOriginalShapeOp.get());
        assertFalse(f.warpAutoRefresh.get());
        @SuppressWarnings("unchecked")
        final Map<String, Object> afterFalse = (Map<String, Object>) setFalse.get("originalShape");
        assertEquals(false, afterFalse.get("autoRefreshAvailable"));

        // set_auto_refresh -> true.
        final Map<String, Object> setTrue = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of(
                        "expectedState",
                        f.state(),
                        "operation",
                        "set_auto_refresh",
                        "deformerId",
                        "Warp1",
                        "autoRefreshAvailable",
                        true));
        assertEquals(true, setTrue.get("ok"), setTrue.toString());
        assertTrue(f.warpAutoRefresh.get());

        // set_auto_refresh missing boolean -> INVALID_ARGUMENT.
        final Map<String, Object> missingFlag = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of("expectedState", f.state(), "operation", "set_auto_refresh", "deformerId", "Warp1"));
        assertEquals(false, missingFlag.get("ok"));
        assertEquals("INVALID_ARGUMENT", missingFlag.get("error"));

        // lock_auto_refresh -> sets autoRefreshAvailable to false.
        final Map<String, Object> lockRes = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of("expectedState", f.state(), "operation", "lock_auto_refresh", "deformerId", "Warp1"));
        assertEquals(true, lockRes.get("ok"), lockRes.toString());
        assertEquals("lock_auto_refresh", f.lastOriginalShapeOp.get());
        assertFalse(f.warpAutoRefresh.get());
        @SuppressWarnings("unchecked")
        final Map<String, Object> afterLock = (Map<String, Object>) lockRes.get("originalShape");
        assertEquals(false, afterLock.get("autoRefreshAvailable"));

        // Stale expectedState fails closed on set_auto_refresh and lock_auto_refresh.
        final Map<String, Object> stale = new LinkedHashMap<>(f.state());
        stale.put("historyRevision", 77L);
        final Map<String, Object> staleSet = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of(
                        "expectedState",
                        stale,
                        "operation",
                        "set_auto_refresh",
                        "deformerId",
                        "Warp1",
                        "autoRefreshAvailable",
                        true));
        assertEquals(false, staleSet.get("ok"));
        assertEquals("STALE_STATE", staleSet.get("error"));
        assertFalse(f.warpAutoRefresh.get());

        final Map<String, Object> staleLock = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of("expectedState", stale, "operation", "lock_auto_refresh", "deformerId", "Warp1"));
        assertEquals(false, staleLock.get("ok"));
        assertEquals("STALE_STATE", staleLock.get("error"));

        // Absent original shape -> hasOriginalShape: false, originalShape: null.
        f.warpHasOriginalShape.set(false);
        final Map<String, Object> absentInspect = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE, Map.of("operation", "inspect", "deformerId", "Warp1"));
        assertEquals(true, absentInspect.get("ok"), absentInspect.toString());
        assertEquals(false, absentInspect.get("hasOriginalShape"));
        assertNull(absentInspect.get("originalShape"));

        // Unsupported version fails closed with UNAVAILABLE.
        f.unsupported = true;
        final Map<String, Object> unavailSet = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of(
                        "expectedState",
                        f.state(),
                        "operation",
                        "set_auto_refresh",
                        "deformerId",
                        "Warp1",
                        "autoRefreshAvailable",
                        false));
        assertEquals(false, unavailSet.get("ok"));
        assertEquals("UNAVAILABLE", unavailSet.get("error"));
        final Map<String, Object> unavailLock = f.call(
                McpDeformerLifecycleDomain.ORIGINAL_SHAPE,
                Map.of("expectedState", f.state(), "operation", "lock_auto_refresh", "deformerId", "Warp1"));
        assertEquals(false, unavailLock.get("ok"));
        assertEquals("UNAVAILABLE", unavailLock.get("error"));
    }

    private static final class Fixture {
        final AtomicBoolean smartExpanded = new AtomicBoolean();
        final AtomicBoolean deletedAndReflected = new AtomicBoolean();
        final AtomicInteger lastEditLevel = new AtomicInteger();
        final AtomicReference<String> lastOriginalShapeOp = new AtomicReference<>();
        final AtomicBoolean warpHasOriginalShape = new AtomicBoolean(true);
        final AtomicBoolean warpAutoRefresh = new AtomicBoolean(true);
        final Instant updatedAt = Instant.parse("2026-04-01T12:30:00Z");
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
                yield warpHasOriginalShape.get();
            }
            case "originalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                if (!warpHasOriginalShape.get()) yield Optional.empty();
                yield Optional.of(new OriginalShape.Warp(
                        List.of(new Point2(-10.5f, 20.25f), new Point2(30.0f, -40.5f)),
                        Optional.of(updatedAt),
                        warpAutoRefresh.get(),
                        OriginalShape.CreationMethod.DEFORMER_CREATED,
                        true,
                        2,
                        3));
            }
            case "setOriginalShapeAutoRefresh" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                lastOriginalShapeOp.set("set_auto_refresh");
                warpAutoRefresh.set((Boolean) args[0]);
                yield null;
            }
            case "lockOriginalShapeAutoRefresh" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                lastOriginalShapeOp.set("lock_auto_refresh");
                warpAutoRefresh.set(false);
                yield null;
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
            case "hasOriginalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                yield true;
            }
            case "originalShape" -> {
                if (unsupported) throw new UnsupportedOperationException("5.2+ only");
                yield Optional.of(new OriginalShape.Rotation(
                        List.of(new Point2(12.5f, -4.25f)),
                        Optional.of(updatedAt),
                        true,
                        OriginalShape.CreationMethod.MANUAL,
                        true,
                        10.0f,
                        45.0f,
                        1.5f,
                        12.5f,
                        20.0f,
                        true,
                        false));
            }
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
