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

    private static final class Fixture implements BlendShapeOperations {
        final String kind;
        final Geometry base;
        Geometry geometry;
        float morphOpacity = 1.0f;
        List<Float> boundKeys = List.of();
        List<WeightLimit> limits = List.of();
        ParameterType type = ParameterType.BLEND_SHAPE;
        int transactions, revision;
        boolean rejectLimits;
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

        @Override
        public Snapshot snapshot() {
            return new Snapshot(
                    "source",
                    new Form("base", base),
                    boundKeys.isEmpty() ? List.of() : List.of(new Key("blend-guid", 1, new Form("morph", geometry))),
                    limits);
        }

        @Override
        public void bind(final List<Float> keys) {
            boundKeys = keys;
        }

        @Override
        public void write(final float key, final Geometry value) {
            assertEquals(1f, key);
            geometry = value;
        }

        @Override
        public void writeOpacity(final float key, final float opacity) {
            assertEquals(1f, key);
            morphOpacity = opacity;
        }

        @Override
        public Map<String, Float> formOpacities() {
            return Map.of("base", 1.0f, "morph", morphOpacity);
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
