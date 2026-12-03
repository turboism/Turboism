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

/** Detached contracts verify routing and transactions; they do not establish native host acceptance. */
class McpBlendShapeDomainTest {
    @ParameterizedTest
    @ValueSource(strings = {"art_mesh", "warp_deformer", "rotation_deformer"})
    void nativeBindingDeltaWriteAndWeightLimitsUseOneTransactionAndRetainReplay(String kind) {
        var f = new Fixture(kind);
        for (var definition : f.tools.definitions()) {
            assertNotNull(definition.get("inputSchema"));
            assertNotNull(definition.get("outputSchema"));
        }
        var bind = f.writeArgs("bind");
        bind.put("keys", List.of(0, 1));
        bind.put("weightLimits", List.of(Map.of("parameterId", "limiter", "key", 1, "weight", .5)));
        var bound = f.call(McpBlendShapeDomain.BIND, bind);
        assertEquals(true, bound.get("ok"), bound.toString());
        assertEquals(1, f.transactions);
        assertEquals(List.of(0f, 1f), f.boundKeys);
        assertEquals(1, f.limits.size());
        assertEquals(.5f, f.limits.get(0).weight());
        assertEquals(bound, f.call(McpBlendShapeDomain.BIND, bind));
        assertEquals(1, f.transactions);
        var write = f.writeArgs("write");
        write.put("key", 1);
        write.put("valueMode", "DELTA");
        write.put(
                "geometry",
                kind.equals("rotation_deformer")
                        ? Map.of("rotation", Map.of("angle", 5, "originX", 2, "originY", 3, "scale", .5))
                        : Map.of("positions", List.of(List.of(2, 3), List.of(4, 5))));
        var written = f.call(McpBlendShapeDomain.WRITE, write);
        assertEquals(true, written.get("ok"), written.toString());
        assertEquals(2, f.transactions);
        assertEquals(f.base, f.snapshot().base().geometry());
        if (kind.equals("rotation_deformer")) {
            assertEquals(new RotationDeformerForm(15, 22, 33, 1.5f, false, false), f.geometry.rotation());
        } else assertEquals(List.of(new Point2(12, 23), new Point2(34, 45)), f.geometry.positions());
        assertEquals(written, f.call(McpBlendShapeDomain.WRITE, write));
        assertEquals(2, f.transactions);
    }

    @Test
    void staleStateOrdinaryParametersAndZeroWritesNeverStartTransactions() {
        var f = new Fixture("art_mesh");
        var bind = f.writeArgs("stale");
        bind.put("keys", List.of(0, 1));
        f.revision++;
        assertEquals("STALE_STATE", f.call(McpBlendShapeDomain.BIND, bind).get("error"));
        var ordinary = f.writeArgs("ordinary");
        ordinary.put("keys", List.of(0, 1));
        f.type = ParameterType.NORMAL;
        assertEquals("STALE_STATE", f.call(McpBlendShapeDomain.BIND, ordinary).get("error"));
        f.type = ParameterType.BLEND_SHAPE;
        var zero = f.writeArgs("zero");
        zero.putAll(Map.of(
                "key",
                0,
                "valueMode",
                "TARGET",
                "geometry",
                Map.of("positions", List.of(List.of(1, 2), List.of(3, 4)))));
        assertEquals("INVALID_ARGUMENT", f.call(McpBlendShapeDomain.WRITE, zero).get("error"));
        assertEquals(0, f.transactions);
    }

    @Test
    void failedWeightUpdateRollsBackTheBindingInItsOwnedTransaction() {
        var f = new Fixture("warp_deformer");
        f.rejectLimits = true;
        var args = f.writeArgs("rollback");
        args.put("keys", List.of(0, 1));
        args.put("weightLimits", List.of(Map.of("parameterId", "limiter", "key", 1, "weight", .5)));
        var result = f.call(McpBlendShapeDomain.BIND, args);
        assertEquals("ROLLED_BACK", result.get("outcome"), result.toString());
        assertEquals(1, f.transactions);
        assertEquals(List.of(), f.boundKeys);
        assertEquals(result, f.call(McpBlendShapeDomain.BIND, args));
    }

    private static final class Fixture implements BlendShapeOperations {
        final String kind;
        final Geometry base;
        Geometry geometry;
        List<Float> boundKeys = List.of();
        List<WeightLimit> limits = List.of();
        ParameterType type = ParameterType.BLEND_SHAPE;
        int transactions, revision;
        boolean rejectLimits;
        final McpToolCatalog tools;

        Fixture(String kind) {
            this.kind = kind;
            base = kind.equals("rotation_deformer")
                    ? new Geometry(List.of(), new RotationDeformerForm(10, 20, 30, 1, false, false))
                    : new Geometry(List.of(new Point2(10, 20), new Point2(30, 40)), null);
            geometry = base;
            var parameter = proxy(Parameter.class, (name, args) -> switch (name) {
                case "id" -> new ParameterId("blend");
                case "guid" -> "blend-guid";
                case "type" -> type;
                case "getMinimumValue", "getDefaultValue", "getValue" -> 0f;
                case "getMaximumValue" -> 1f;
                case "repeat", "combined" -> Optional.of(false);
                case "combinedWith" -> Optional.empty();
                default -> throw new AssertionError(name);
            });
            var parameters = proxy(Parameters.class, (name, args) -> switch (name) {
                case "all" -> List.of(parameter);
                case "find" -> parameter;
                default -> throw new AssertionError(name);
            });
            var model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "parameters" -> parameters;
                case "parameterBindings" ->
                    proxy(ParameterBindingOperations.class, (method, values) -> {
                        assertEquals("blendShapes", method, "Ordinary grid binding must never author morph targets");
                        assertEquals("object", ((ParameterBindingTarget) values[0]).id());
                        return this;
                    });
                default -> throw new AssertionError(name);
            });
            AuthoringTransactionService service = new AuthoringTransactionService() {
                public <T> AuthoringTransactionResult<T> execute(
                        AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                    transactions++;
                    var beforeKeys = boundKeys;
                    var beforeGeometry = geometry;
                    var beforeLimits = limits;
                    var beforeHistory = history();
                    try {
                        T value = work.run();
                        revision++;
                        return AuthoringTransactionResult.committed(
                                value,
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.of("entry")));
                    } catch (Exception failure) {
                        boundKeys = beforeKeys;
                        geometry = beforeGeometry;
                        limits = beforeLimits;
                        return AuthoringTransactionResult.rolledBack(
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.empty()),
                                "test.rollback");
                    }
                }
            };
            var facade = proxy(CubismFacade.class, (name, args) -> {
                assertEquals("authoringTransactions", name);
                return service;
            });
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

        Map<String, Object> args() {
            return new LinkedHashMap<>(
                    Map.of("documentId", "document", "modelId", "model", "kind", kind, "objectId", "object"));
        }

        Map<String, Object> writeArgs(String operation) {
            var args = args();
            var read = call(McpBlendShapeDomain.READ, args);
            assertEquals(true, read.get("ok"), read.toString());
            args.put("expectedHash", read.get("stateHash"));
            args.put("parameterId", "blend");
            args.put("operationId", operation);
            return args;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }

        public Snapshot snapshot() {
            return new Snapshot(
                    "source",
                    new Form("base", base),
                    boundKeys.isEmpty() ? List.of() : List.of(new Key("blend-guid", 1, new Form("morph", geometry))),
                    limits);
        }

        public void bind(List<Float> keys) {
            boundKeys = keys;
        }

        public void write(float key, Geometry value) {
            assertEquals(1f, key);
            geometry = value;
        }

        public void setWeightLimits(List<WeightLimit> values) {
            if (rejectLimits) throw new UnsupportedOperationException();
            limits = values;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (proxy, method, args) -> body.apply(method.getName(), args));
    }
}
