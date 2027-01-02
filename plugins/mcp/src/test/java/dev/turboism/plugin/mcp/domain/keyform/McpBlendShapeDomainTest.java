package dev.turboism.plugin.mcp.domain.keyform;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies batched blend-shape read/apply routing, readOnlyHint, opacity authoring, and transaction rollback. */
class McpBlendShapeDomainTest {
    @ParameterizedTest
    @ValueSource(strings = {"art_mesh", "warp_deformer", "rotation_deformer"})
    void batchApplyAutoBindsWritesDeltaGeometryOpacityAndWeightLimitsInOneTransaction(final String kind) {
        final var f = new Fixture(kind);
        final Map<String, Object> readDef = f.tools.definitions().stream()
                .filter(d -> McpBlendShapeDomain.READ.equals(d.get("name")))
                .findFirst()
                .orElseThrow();
        @SuppressWarnings("unchecked")
        final Map<String, Object> annotations = (Map<String, Object>) readDef.get("annotations");
        assertEquals(Boolean.TRUE, annotations.get("readOnlyHint"));

        final var beforeRead = f.call(McpBlendShapeDomain.READ, Map.of("kind", kind, "objectId", "object"));
        assertEquals(true, beforeRead.get("ok"), beforeRead.toString());
        assertEquals(List.of(), beforeRead.get("parameters"));
        assertFalse(beforeRead.containsKey("objects"));

        final Map<String, Object> op = new LinkedHashMap<>();
        op.put("kind", kind);
        op.put("objectId", "object");
        op.put("parameterId", "blend");
        op.put("key", 1);
        op.put("valueMode", "DELTA");
        op.put(
                "geometry",
                kind.equals("rotation_deformer")
                        ? Map.of("rotation", Map.of("angle", 5, "originX", 2, "originY", 3, "scale", 0.5))
                        : Map.of("positions", List.of(List.of(2, 3), List.of(4, 5))));
        op.put("opacity", 0.0);
        op.put("weightLimits", List.of(Map.of("parameterId", "limiter", "key", 1, "weight", 0.5)));

        final var applied = f.call(McpBlendShapeDomain.APPLY, Map.of("operations", List.of(op)));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(1, applied.get("appliedCount"));
        assertEquals(1, f.transactions);
        assertEquals(List.of(0f, 1f), f.boundKeys);
        assertEquals(0.0f, f.morphOpacity);
        assertEquals(1, f.limits.size());
        assertEquals(0.5f, f.limits.get(0).weight());
        if (kind.equals("rotation_deformer")) {
            assertEquals(new RotationDeformerForm(15, 22, 33, 1.5f, false, false), f.geometry.rotation());
        } else {
            assertEquals(List.of(new Point2(12, 23), new Point2(34, 45)), f.geometry.positions());
        }

        final var afterRead = f.call(McpBlendShapeDomain.READ, Map.of("kind", kind, "objectId", "object"));
        assertEquals(true, afterRead.get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) afterRead.get("parameters");
        assertEquals(1, params.size());
    }

    @Test
    void failedWeightUpdateRollsBackBindingInOwnedTransaction() {
        final var f = new Fixture("warp_deformer");
        f.rejectLimits = true;
        final var op = Map.of(
                "kind",
                "warp_deformer",
                "objectId",
                "object",
                "parameterId",
                "blend",
                "keys",
                List.of(0, 1),
                "weightLimits",
                List.of(Map.of("parameterId", "limiter", "key", 1, "weight", 0.5)));
        final var result = f.call(McpBlendShapeDomain.APPLY, Map.of("operations", List.of(op)));
        assertEquals(false, result.get("ok"));
        assertEquals("ROLLED_BACK", result.get("transactionOutcome"));
        assertEquals(List.of(), f.boundKeys);
    }

    @Test
    void drawOrderColorsAndKeyLifecycleRoundTripThroughMcpReadAndApply() {
        final var f = new Fixture("art_mesh");
        final Map<String, Object> tint = Map.of("red", 0.8, "green", 0.5, "blue", 0.25, "alpha", 1.0);
        final Map<String, Object> glow = Map.of("red", 0.1, "green", 0.2, "blue", 0.3, "alpha", 1.0);

        final Map<String, Object> upsert = new LinkedHashMap<>();
        upsert.put("kind", "art_mesh");
        upsert.put("objectId", "object");
        upsert.put("parameterId", "blend");
        upsert.put("key", 0.5);
        upsert.put("drawOrder", 750);
        upsert.put("multiplyColor", tint);
        upsert.put("screenColor", glow);

        final var applied = f.call(McpBlendShapeDomain.APPLY, Map.of("operations", List.of(upsert)));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(750, f.morphDrawOrder);
        assertEquals(new Color(0.8f, 0.5f, 0.25f, 1.0f), f.morphMultiply);
        assertEquals(new Color(0.1f, 0.2f, 0.3f, 1.0f), f.morphScreen);

        final var read = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object"));
        assertEquals(true, read.get("ok"), read.toString());
        @SuppressWarnings("unchecked")
        final Map<String, Object> baseMap = (Map<String, Object>) read.get("base");
        assertEquals(500, baseMap.get("drawOrder"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys =
                (List<Map<String, Object>>) params.get(0).get("keys");
        assertEquals(1, keys.size());
        assertEquals(0.5f, ((Number) keys.get(0).get("key")).floatValue());
        assertEquals(750, keys.get(0).get("drawOrder"));
        assertEquals(
                Map.of("red", 0.8f, "green", 0.5f, "blue", 0.25f, "alpha", 1.0f),
                keys.get(0).get("multiplyColor"));
        assertEquals(
                Map.of("red", 0.1f, "green", 0.2f, "blue", 0.3f, "alpha", 1.0f),
                keys.get(0).get("screenColor"));

        // Move key 0.5 -> 0.75
        final var move = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "action",
                                "move_key",
                                "fromKey",
                                0.5,
                                "toKey",
                                0.75))));
        assertEquals(true, move.get("ok"), move.toString());
        assertEquals(List.of(0.75f), f.nonDefaultKeys());

        // Delete key 0.75
        final var delete = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "action",
                                "delete_key",
                                "key",
                                0.75))));
        assertEquals(true, delete.get("ok"), delete.toString());
        assertEquals(List.of(), f.nonDefaultKeys());

        // Re-bind then unbind
        assertEquals(
                true,
                f.call(
                                McpBlendShapeDomain.APPLY,
                                Map.of(
                                        "operations",
                                        List.of(Map.of(
                                                "kind",
                                                "art_mesh",
                                                "objectId",
                                                "object",
                                                "parameterId",
                                                "blend",
                                                "keys",
                                                List.of(0, 0.5, 1)))))
                        .get("ok"));
        assertEquals(List.of(0.5f, 1.0f), f.nonDefaultKeys());
        final var unbind = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "action",
                                "unbind"))));
        assertEquals(true, unbind.get("ok"), unbind.toString());
        assertEquals(List.of(), f.nonDefaultKeys());
    }

    @Test
    void deformerRejectsDrawOrderWriteInMcpApply() {
        final var f = new Fixture("warp_deformer");
        final var result = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "drawOrder",
                                600))));
        assertEquals(false, result.get("ok"));
        assertEquals("ROLLED_BACK", result.get("transactionOutcome"));
    }

    @Test
    void bakeExtendedInterpolationAndReadSummaryFlagsRouteThroughBlendShapeOperations() {
        final var f = new Fixture("art_mesh");
        f.boundKeys = List.of(0f, 1f);
        f.interpolationDiagnostics = new ParameterInterpolationDiagnostics(
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 2, 1.0f),
                true,
                false,
                false,
                List.of(0.0f, 0.333f, 0.666f, 1.0f));

        final var beforeRead = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object"));
        assertEquals(true, beforeRead.get("ok"), beforeRead.toString());
        assertEquals(true, beforeRead.get("extendedInterpolationEnabled"));
        assertEquals(false, beforeRead.get("extendedInterpolationContainsIllegal"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> beforeParams = (List<Map<String, Object>>) beforeRead.get("parameters");
        assertEquals(1, beforeParams.size());
        assertEquals(true, beforeParams.get(0).get("extendedInterpolationEnabled"));
        assertEquals("ELLIPSE", beforeParams.get(0).get("extendedInterpolationMethod"));
        assertEquals(false, beforeParams.get(0).get("extendedInterpolationIllegal"));

        final var baked = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "bake_extended_interpolation",
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend"))));
        assertEquals(true, baked.get("ok"), baked.toString());
        assertEquals(1, baked.get("appliedCount"));
        assertEquals(1, f.bakeCalls);

        final var afterRead = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object"));
        assertEquals(true, afterRead.get("ok"), afterRead.toString());
        assertEquals(false, afterRead.get("extendedInterpolationEnabled"));
    }

    @Test
    void artPathObservesAndWritesDrawOrderAndColors() {
        final var f = new Fixture("art_path");
        final var applied = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_path",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "drawOrder",
                                680,
                                "multiplyColor",
                                Map.of("red", 0.5, "green", 0.6, "blue", 0.7, "alpha", 1.0)))));
        assertEquals(true, applied.get("ok"), applied.toString());
        final var read = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_path", "objectId", "object"));
        assertEquals(true, read.get("ok"), read.toString());
        @SuppressWarnings("unchecked")
        final Map<String, Object> base = (Map<String, Object>) read.get("base");
        assertEquals(500, base.get("drawOrder"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys =
                (List<Map<String, Object>>) params.get(0).get("keys");
        assertEquals(680, keys.get(0).get("drawOrder"));
    }

    @Test
    void glueIntensityReadWriteAndAttributeOnlyOmission() {
        final var f = new Fixture("glue");
        final var applied = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "glue",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "intensity",
                                0.75))));
        assertEquals(true, applied.get("ok"), applied.toString());
        final var read = f.call(McpBlendShapeDomain.READ, Map.of("kind", "glue", "objectId", "object"));
        assertEquals(true, read.get("ok"), read.toString());
        @SuppressWarnings("unchecked")
        final Map<String, Object> base = (Map<String, Object>) read.get("base");
        assertFalse(base.containsKey("geometry"));
        assertFalse(base.containsKey("opacity"));
        assertEquals(0.5f, ((Number) base.get("intensity")).floatValue(), 1e-5f);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys =
                (List<Map<String, Object>>) params.get(0).get("keys");
        assertFalse(keys.get(0).containsKey("geometry"));
        assertFalse(keys.get(0).containsKey("opacity"));
        assertEquals(0.75f, ((Number) keys.get(0).get("intensity")).floatValue(), 1e-5f);

        // Geometry write on attribute-only target fails closed with UNAVAILABLE
        final var rejected = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "glue",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "geometry",
                                Map.of("positions", List.of(List.of(1, 2)))))));
        assertEquals(false, rejected.get("ok"));
        assertEquals("UNAVAILABLE", rejected.get("error"));
        assertEquals("ROLLED_BACK", rejected.get("transactionOutcome"));
    }

    @Test
    void partPre53SupportsDrawOrderAndRejectsOpacityWhile53SupportsBoth() {
        final var pre53 = new Fixture("part", false);
        final var okDrawOrder = pre53.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "drawOrder",
                                620))));
        assertEquals(true, okDrawOrder.get("ok"), okDrawOrder.toString());
        final var rejectedOpacity = pre53.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "opacity",
                                0.5))));
        assertEquals(false, rejectedOpacity.get("ok"));
        assertEquals("UNAVAILABLE", rejectedOpacity.get("error"));
        assertEquals("ROLLED_BACK", rejectedOpacity.get("transactionOutcome"));

        final var v53 = new Fixture("part", true);
        final var okOpacity = v53.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "part",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "drawOrder",
                                620,
                                "opacity",
                                0.5))));
        assertEquals(true, okOpacity.get("ok"), okOpacity.toString());
        final var read53 = v53.call(McpBlendShapeDomain.READ, Map.of("kind", "part", "objectId", "object"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> base53 = (Map<String, Object>) read53.get("base");
        assertFalse(base53.containsKey("geometry"));
        assertEquals(1.0f, ((Number) base53.get("opacity")).floatValue(), 1e-5f);
    }

    @Test
    void aliasFailsClosedPre53AndSucceedsOn53() {
        final var pre53 = new Fixture("alias", false);
        final var pre53Read = pre53.call(McpBlendShapeDomain.READ, Map.of("kind", "alias", "objectId", "object"));
        assertEquals(false, pre53Read.get("ok"));
        assertEquals("UNAVAILABLE", pre53Read.get("error"));

        final var v53 = new Fixture("alias", true);
        final var applied = v53.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "alias",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "opacity",
                                0.4,
                                "drawOrder",
                                777))));
        assertEquals(true, applied.get("ok"), applied.toString());
        final var read = v53.call(McpBlendShapeDomain.READ, Map.of("kind", "alias", "objectId", "object"));
        assertEquals(true, read.get("ok"), read.toString());
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys =
                (List<Map<String, Object>>) params.get(0).get("keys");
        assertEquals(777, keys.get(0).get("drawOrder"));
        assertEquals(0.4f, ((Number) keys.get(0).get("opacity")).floatValue(), 1e-5f);
    }

    @Test
    void editBaseParametersWriteReadCaptureAndClearInMcp() {
        final var f = new Fixture("art_mesh");
        final var written = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1,
                                "editBaseParameters",
                                List.of(Map.of("parameterId", "ParamAngleX", "value", 15.0))))));
        assertEquals(true, written.get("ok"), written.toString());

        final var read1 = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params1 = (List<Map<String, Object>>) read1.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys1 =
                (List<Map<String, Object>>) params1.get(0).get("keys");
        assertEquals(
                List.of(Map.of("parameterId", "ParamAngleX", "value", 15.0f)),
                keys1.get(0).get("editBaseParameters"));

        final var captured = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "capture_edit_base_parameters",
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1))));
        assertEquals(true, captured.get("ok"), captured.toString());
        assertEquals(1, f.captureBaseCalls);

        final var cleared = f.call(
                McpBlendShapeDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "clear_edit_base_parameters",
                                "kind",
                                "art_mesh",
                                "objectId",
                                "object",
                                "parameterId",
                                "blend",
                                "key",
                                1))));
        assertEquals(true, cleared.get("ok"), cleared.toString());
        final var read2 = f.call(McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params2 = (List<Map<String, Object>>) read2.get("parameters");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> keys2 =
                (List<Map<String, Object>>) params2.get(0).get("keys");
        assertFalse(keys2.get(0).containsKey("editBaseParameters"));
    }

    @Test
    void readWithoutGeometrySkipsSnapshotAndOpensSingleReadScope() {
        final var f = new Fixture("art_mesh", true, true);
        f.boundKeys = List.of(0f, 0.5f, 1f);
        f.boundKeys2 = List.of(0f, 1f);

        final var result = f.call(
                McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object", "includeGeometry", false));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(0, f.snapshotCalls, "read(includeGeometry=false) must never call snapshot()");
        assertEquals(1, f.metadataCalls, "read(includeGeometry=false) must call metadata() once per object");
        assertEquals(
                2, f.weightLimitsCalls, "read(includeGeometry=false) must call weightLimits() once per bound param");
        assertEquals(1, f.openReadScopeCalls, "read() must open a single ReadScope");
        assertEquals(1, f.closeReadScopeCalls, "read() must close its ReadScope");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) result.get("parameters");
        assertEquals(2, params.size());
    }

    @Test
    void readWithGeometryCallsSingleSnapshotAndPerParameterWeightLimitsInOneReadScope() {
        final var f = new Fixture("art_mesh", true, true);
        f.boundKeys = List.of(0f, 0.5f, 1f);
        f.boundKeys2 = List.of(0f, 1f);

        final var result = f.call(
                McpBlendShapeDomain.READ, Map.of("kind", "art_mesh", "objectId", "object", "includeGeometry", true));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(1, f.snapshotCalls, "read(includeGeometry=true) must call snapshot() exactly once per object");
        assertEquals(0, f.metadataCalls, "read(includeGeometry=true) must not call metadata()");
        assertEquals(
                2, f.weightLimitsCalls, "read(includeGeometry=true) must call weightLimits() once per bound param");
        assertEquals(1, f.openReadScopeCalls, "read() must open a single ReadScope");
        assertEquals(1, f.closeReadScopeCalls, "read() must close its ReadScope");
        @SuppressWarnings("unchecked")
        final Map<String, Object> base = (Map<String, Object>) result.get("base");
        assertTrue(base.containsKey("geometry"));
    }

    @Test
    void applyAttributeOnlyAndKeyBindingOperationsNeverCallSnapshot() {
        final var f = new Fixture("art_mesh");
        final Map<String, Object> op = new LinkedHashMap<>();
        op.put("kind", "art_mesh");
        op.put("objectId", "object");
        op.put("parameterId", "blend");
        op.put("key", 1);
        op.put("opacity", 0.5);
        op.put("drawOrder", 650);
        op.put("multiplyColor", Map.of("red", 0.8, "green", 0.5, "blue", 0.25, "alpha", 1.0));
        op.put("screenColor", Map.of("red", 0.1, "green", 0.2, "blue", 0.3, "alpha", 1.0));
        op.put("weightLimits", List.of(Map.of("parameterId", "limiter", "key", 1, "weight", 0.5)));

        final var applied = f.call(McpBlendShapeDomain.APPLY, Map.of("operations", List.of(op)));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(0, f.snapshotCalls, "pure attribute/bind/weight-limit apply() must never call snapshot()");
        assertTrue(f.metadataCalls >= 1, "apply() should check existing keys via metadata()");
    }

    @Test
    void applyGeometryMutationCallsSnapshotAtMostOnceEvenAfterAutoBind() {
        final var f = new Fixture("art_mesh");
        final Map<String, Object> op = new LinkedHashMap<>();
        op.put("kind", "art_mesh");
        op.put("objectId", "object");
        op.put("parameterId", "blend");
        op.put("key", 1);
        op.put("valueMode", "DELTA");
        op.put("geometry", Map.of("positions", List.of(List.of(2, 3), List.of(4, 5))));

        final var applied = f.call(McpBlendShapeDomain.APPLY, Map.of("operations", List.of(op)));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(
                1,
                f.snapshotCalls,
                "geometry/transform/pointDeltas apply() must call snapshot() at most once even after auto-bind");
    }

    private static final class Fixture implements BlendShapeOperations {
        final String kind;
        final boolean extended53;
        final boolean twoParams;
        final Geometry base;
        Geometry geometry;
        float morphOpacity = 1.0f;
        float morphIntensity = 0.5f;
        int morphDrawOrder = 500;
        Color morphMultiply = new Color(1f, 1f, 1f, 1f);
        Color morphScreen = new Color(0f, 0f, 0f, 1f);
        Map<ParameterId, Float> editBase = Map.of();
        List<Float> boundKeys = List.of();
        List<Float> boundKeys2 = List.of();
        List<WeightLimit> limits = List.of();
        ParameterType type = ParameterType.BLEND_SHAPE;
        int transactions, revision, bakeCalls, captureBaseCalls;
        int snapshotCalls, metadataCalls, weightLimitsCalls;
        int openReadScopeCalls, closeReadScopeCalls;
        boolean rejectLimits;
        ParameterInterpolationDiagnostics interpolationDiagnostics = new ParameterInterpolationDiagnostics(
                new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0f),
                false,
                false,
                false,
                List.of());
        final McpToolCatalog tools;

        Fixture(final String kind) {
            this(kind, true, false);
        }

        Fixture(final String kind, final boolean extended53) {
            this(kind, extended53, false);
        }

        Fixture(final String kind, final boolean extended53, final boolean twoParams) {
            this.kind = kind;
            this.extended53 = extended53;
            this.twoParams = twoParams;
            base = switch (kind) {
                case "rotation_deformer" ->
                    new Geometry(List.of(), new RotationDeformerForm(10, 20, 30, 1, false, false));
                case "glue", "part", "alias" -> Geometry.attributeOnly();
                default -> new Geometry(List.of(new Point2(10, 20), new Point2(30, 40)), null);
            };
            geometry = base;
            final var parameter = proxy(Parameter.class, (name, args) -> switch (name) {
                case "id" -> new ParameterId("blend");
                case "guid" -> "blend-guid";
                case "type" -> type;
                case "getMinimumValue", "getDefaultValue", "getValue" -> 0f;
                case "getMaximumValue" -> 1f;
                case "repeat", "combined" -> Optional.of(false);
                case "combinedWith" -> Optional.empty();
                default -> throw new AssertionError(name);
            });
            final var parameter2 = proxy(Parameter.class, (name, args) -> switch (name) {
                case "id" -> new ParameterId("blend2");
                case "guid" -> "blend2-guid";
                case "type" -> ParameterType.BLEND_SHAPE;
                case "getMinimumValue", "getDefaultValue", "getValue" -> 0f;
                case "getMaximumValue" -> 1f;
                case "repeat", "combined" -> Optional.of(false);
                case "combinedWith" -> Optional.empty();
                default -> throw new AssertionError(name);
            });
            final List<Parameter> allParams = twoParams ? List.of(parameter, parameter2) : List.of(parameter);
            final var parameters = proxy(Parameters.class, (name, args) -> switch (name) {
                case "all" -> allParams;
                case "find" -> args[0].equals(new ParameterId("blend2")) && twoParams ? parameter2 : parameter;
                default -> throw new AssertionError(name);
            });
            final var model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "openReadScope" -> {
                    openReadScopeCalls++;
                    yield (CubismModel.ReadScope) () -> closeReadScopeCalls++;
                }
                case "parameters" -> parameters;
                case "parameterBindings" ->
                    proxy(ParameterBindingOperations.class, (method, values) -> {
                        assertEquals("blendShapes", method);
                        return this;
                    });
                default -> throw new AssertionError(name);
            });
            final AuthoringTransactionService service = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    transactions++;
                    final var beforeKeys = boundKeys;
                    final var beforeGeometry = geometry;
                    final var beforeOpacity = morphOpacity;
                    final var beforeDrawOrder = morphDrawOrder;
                    final var beforeMultiply = morphMultiply;
                    final var beforeScreen = morphScreen;
                    final var beforeLimits = limits;
                    final var beforeHistory = history();
                    try {
                        final T value = work.run();
                        revision++;
                        return AuthoringTransactionResult.committed(
                                value,
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.of("entry")));
                    } catch (Exception failure) {
                        boundKeys = beforeKeys;
                        geometry = beforeGeometry;
                        morphOpacity = beforeOpacity;
                        morphDrawOrder = beforeDrawOrder;
                        morphMultiply = beforeMultiply;
                        morphScreen = beforeScreen;
                        limits = beforeLimits;
                        return AuthoringTransactionResult.rolledBack(
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.empty()),
                                "test.rollback");
                    }
                }
            };
            final var facade = proxy(CubismFacade.class, (name, args) -> service);
            tools = new McpBlendShapeDomain(
                            facade,
                            new McpExecutionBridge(new FakeDirectUiScheduler()),
                            () -> new McpStoredAuthoringDomain.Context(
                                    model, Map.of("documentId", "document", "modelId", "model", "revision", revision)))
                    .tools();
        }

        HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    revision,
                    0,
                    List.of(),
                    false,
                    false,
                    "document",
                    "manager");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String name, final Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }

        List<Float> nonDefaultKeys() {
            return boundKeys.stream().filter(k -> k != 0f).toList();
        }

        @Override
        public Snapshot snapshot() {
            snapshotCalls++;
            if ("alias".equals(kind) && !extended53) {
                throw new UnsupportedOperationException("Alias requires Cubism 5.3+");
            }
            final var keys = new ArrayList<Key>();
            for (final float k : nonDefaultKeys()) {
                keys.add(new Key("blend-guid", k, new Form("morph", geometry)));
            }
            for (final float k : boundKeys2) {
                if (k != 0f) {
                    keys.add(new Key("blend2-guid", k, new Form("morph", geometry)));
                }
            }
            return new Snapshot("source", new Form("base", base), keys, limits);
        }

        @Override
        public Metadata metadata() {
            metadataCalls++;
            if ("alias".equals(kind) && !extended53) {
                throw new UnsupportedOperationException("Alias requires Cubism 5.3+");
            }
            final var keys = new ArrayList<KeyMetadata>();
            for (final float k : nonDefaultKeys()) {
                keys.add(new KeyMetadata("blend-guid", k, "morph"));
            }
            for (final float k : boundKeys2) {
                if (k != 0f) {
                    keys.add(new KeyMetadata("blend2-guid", k, "morph"));
                }
            }
            return new Metadata("source", "base", keys, limits);
        }

        @Override
        public List<WeightLimit> weightLimits() {
            weightLimitsCalls++;
            if ("alias".equals(kind) && !extended53) {
                throw new UnsupportedOperationException("Alias requires Cubism 5.3+");
            }
            return limits;
        }

        @Override
        public void bind(final List<Float> keys) {
            boundKeys = List.copyOf(keys);
        }

        @Override
        public void deleteKey(final float key) {
            final var next = boundKeys.stream().filter(k -> k != key).toList();
            boundKeys = next.size() <= 1 ? List.of() : next;
            if (nonDefaultKeys().isEmpty()) {
                limits = List.of();
            }
        }

        @Override
        public void unbind() {
            boundKeys = List.of();
            limits = List.of();
        }

        @Override
        public void moveKey(final float fromKey, final float toKey) {
            boundKeys = boundKeys.stream().map(k -> k == fromKey ? toKey : k).toList();
        }

        @Override
        public void write(final float key, final Geometry value) {
            assertTrue(nonDefaultKeys().contains(key));
            geometry = value;
        }

        @Override
        public void writeOpacity(final float key, final float opacity) {
            if ("glue".equals(kind) || (("part".equals(kind) || "alias".equals(kind)) && !extended53)) {
                throw new UnsupportedOperationException("Opacity unsupported on " + kind);
            }
            assertTrue(nonDefaultKeys().contains(key));
            morphOpacity = opacity;
        }

        @Override
        public Map<String, Float> formOpacities() {
            if ("glue".equals(kind) || (("part".equals(kind) || "alias".equals(kind)) && !extended53)) {
                return Map.of();
            }
            return Map.of("base", 1.0f, "morph", morphOpacity);
        }

        @Override
        public ParameterInterpolationDiagnostics interpolationDiagnostics() {
            return interpolationDiagnostics;
        }

        @Override
        public void bakeExtendedInterpolation() {
            bakeCalls++;
            interpolationDiagnostics = new ParameterInterpolationDiagnostics(
                    new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0f),
                    false,
                    false,
                    false,
                    List.of());
        }

        @Override
        public void writeDrawOrder(final float key, final int drawOrder) {
            if (!"art_mesh".equals(kind)
                    && !"art_path".equals(kind)
                    && !"part".equals(kind)
                    && !("alias".equals(kind) && extended53)) {
                throw new UnsupportedOperationException("Draw order unsupported on " + kind);
            }
            assertTrue(nonDefaultKeys().contains(key));
            morphDrawOrder = drawOrder;
        }

        @Override
        public Map<String, Integer> formDrawOrders() {
            return ("art_mesh".equals(kind)
                            || "art_path".equals(kind)
                            || "part".equals(kind)
                            || ("alias".equals(kind) && extended53))
                    ? Map.of("base", 500, "morph", morphDrawOrder)
                    : Map.of();
        }

        @Override
        public void writeGlueIntensity(final float key, final float intensity) {
            if (!"glue".equals(kind)) {
                throw new UnsupportedOperationException("Glue intensity unsupported on " + kind);
            }
            assertTrue(nonDefaultKeys().contains(key));
            morphIntensity = intensity;
        }

        @Override
        public Map<String, Float> formGlueIntensities() {
            return "glue".equals(kind) ? Map.of("base", 0.5f, "morph", morphIntensity) : Map.of();
        }

        @Override
        public Map<ParameterId, Float> editBaseParameters(final float key) {
            return editBase;
        }

        @Override
        public void captureEditBaseParameters(final float key) {
            assertTrue(nonDefaultKeys().contains(key));
            captureBaseCalls++;
            editBase = Map.of(new ParameterId("ParamAngleX"), 0.0f);
        }

        @Override
        public void writeEditBaseParameters(final float key, final Map<ParameterId, Float> baseParameters) {
            assertTrue(nonDefaultKeys().contains(key));
            editBase = Map.copyOf(baseParameters);
        }

        @Override
        public void clearEditBaseParameters(final float key) {
            assertTrue(nonDefaultKeys().contains(key));
            editBase = Map.of();
        }

        @Override
        public void writeMultiplyColor(final float key, final Color color) {
            assertTrue(nonDefaultKeys().contains(key));
            morphMultiply = color;
        }

        @Override
        public Map<String, Color> formMultiplyColors() {
            return Map.of("base", new Color(1f, 1f, 1f, 1f), "morph", morphMultiply);
        }

        @Override
        public void writeScreenColor(final float key, final Color color) {
            assertTrue(nonDefaultKeys().contains(key));
            morphScreen = color;
        }

        @Override
        public Map<String, Color> formScreenColors() {
            return Map.of("base", new Color(0f, 0f, 0f, 1f), "morph", morphScreen);
        }

        @Override
        public void setWeightLimits(final List<WeightLimit> values) {
            if (rejectLimits) throw new UnsupportedOperationException();
            limits = values;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (proxy, method, args) -> body.apply(method.getName(), args));
    }
}
