package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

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

    private static final class Fixture implements BlendShapeOperations {
        final String kind;
        final Geometry base;
        Geometry geometry;
        float morphOpacity = 1.0f;
        int morphDrawOrder = 500;
        Color morphMultiply = new Color(1f, 1f, 1f, 1f);
        Color morphScreen = new Color(0f, 0f, 0f, 1f);
        List<Float> boundKeys = List.of();
        List<WeightLimit> limits = List.of();
        ParameterType type = ParameterType.BLEND_SHAPE;
        int transactions, revision, bakeCalls;
        boolean rejectLimits;
        ParameterInterpolationDiagnostics interpolationDiagnostics = new ParameterInterpolationDiagnostics(
                new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0f),
                false,
                false,
                false,
                List.of());
        final McpToolCatalog tools;

        Fixture(final String kind) {
            this.kind = kind;
            base = kind.equals("rotation_deformer")
                    ? new Geometry(List.of(), new RotationDeformerForm(10, 20, 30, 1, false, false))
                    : new Geometry(List.of(new Point2(10, 20), new Point2(30, 40)), null);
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
            final var parameters = proxy(Parameters.class, (name, args) -> switch (name) {
                case "all" -> List.of(parameter);
                case "find" -> parameter;
                default -> throw new AssertionError(name);
            });
            final var model = proxy(CubismModel.class, (name, args) -> switch (name) {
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
            final var keys = nonDefaultKeys().stream()
                    .map(k -> new Key("blend-guid", k, new Form("morph", geometry)))
                    .toList();
            return new Snapshot("source", new Form("base", base), keys, limits);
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
            assertTrue(nonDefaultKeys().contains(key));
            morphOpacity = opacity;
        }

        @Override
        public Map<String, Float> formOpacities() {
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
            if (!"art_mesh".equals(kind)) {
                throw new UnsupportedOperationException("Draw order is only supported on ArtMesh");
            }
            assertTrue(nonDefaultKeys().contains(key));
            morphDrawOrder = drawOrder;
        }

        @Override
        public Map<String, Integer> formDrawOrders() {
            return "art_mesh".equals(kind) ? Map.of("base", 500, "morph", morphDrawOrder) : Map.of();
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
