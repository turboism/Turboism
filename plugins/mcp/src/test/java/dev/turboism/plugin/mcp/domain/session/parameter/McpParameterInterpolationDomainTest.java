package dev.turboism.plugin.mcp.domain.session.parameter;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies batched extended interpolation read/apply routing, multi-axis writes, filtering, and transaction rollback. */
class McpParameterInterpolationDomainTest {
    private static final ParameterInterpolation LINEAR =
            new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0F);

    @ParameterizedTest
    @ValueSource(strings = {"art_mesh", "warp_deformer", "rotation_deformer"})
    void singleAndMultiAxisApplyRouteToSdkAndReadBackAcrossTargets(final String kind) {
        final var f = new Fixture();
        final Map<String, Object> readDef = f.tools.definitions().stream()
                .filter(d -> McpParameterInterpolationDomain.READ.equals(d.get("name")))
                .findFirst()
                .orElseThrow();
        @SuppressWarnings("unchecked")
        final Map<String, Object> annotations = (Map<String, Object>) readDef.get("annotations");
        assertEquals(Boolean.TRUE, annotations.get("readOnlyHint"));

        final String objectId = Fixture.objectIdFor(kind);
        final var beforeRead = f.call(McpParameterInterpolationDomain.READ, Map.of("kind", kind, "objectId", objectId));
        assertEquals(true, beforeRead.get("ok"), beforeRead.toString());
        assertEquals(kind, beforeRead.get("kind"));
        assertEquals(objectId, beforeRead.get("objectId"));
        assertFalse(beforeRead.containsKey("objects"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> beforeParams = (List<Map<String, Object>>) beforeRead.get("parameters");
        // BlendShape parameter must be excluded from ordinary interpolation reads.
        assertEquals(
                List.of("ParamAngleX", "ParamAngleY"),
                beforeParams.stream().map(r -> r.get("parameterId")).toList());
        assertEquals("LINEAR", beforeParams.get(0).get("method"));
        assertEquals(3, beforeParams.get(0).get("keyCount"));

        // Single-axis apply -> ParameterBindingOperations#setInterpolation
        final Map<String, Object> singleOp = Map.of(
                "kind",
                kind,
                "objectId",
                objectId,
                "parameterId",
                "ParamAngleX",
                "method",
                "ELLIPSE",
                "insertPointCount",
                2,
                "angleScale",
                1.25);
        final var singleApplied =
                f.call(McpParameterInterpolationDomain.APPLY, Map.of("operations", List.of(singleOp)));
        assertEquals(true, singleApplied.get("ok"), singleApplied.toString());
        assertEquals(1, singleApplied.get("appliedCount"));
        assertEquals("COMMITTED", singleApplied.get("transactionOutcome"));
        assertEquals(1, f.transactions);
        assertEquals(1, f.singleWriteCalls);
        assertEquals(0, f.batchWriteCalls);

        // Multi-axis apply -> ParameterBindingBatchOperations#setInterpolations (including SNS_CURVE)
        final Map<String, Object> multiOp = Map.of(
                "kind",
                kind,
                "objectId",
                objectId,
                "axes",
                List.of(
                        Map.of(
                                "parameterId",
                                "ParamAngleX",
                                "method",
                                "SNS_CURVE",
                                "insertPointCount",
                                3,
                                "angleScale",
                                1.0),
                        Map.of(
                                "parameterId",
                                "ParamAngleY",
                                "method",
                                "ELLIPSE",
                                "insertPointCount",
                                1,
                                "angleScale",
                                0.75)));
        final var multiApplied = f.call(McpParameterInterpolationDomain.APPLY, Map.of("operations", List.of(multiOp)));
        assertEquals(true, multiApplied.get("ok"), multiApplied.toString());
        assertEquals(1, multiApplied.get("appliedCount"));
        assertEquals(2, f.transactions);
        assertEquals(1, f.singleWriteCalls);
        assertEquals(1, f.batchWriteCalls);

        final var afterRead = f.call(
                McpParameterInterpolationDomain.READ,
                Map.of("kind", kind, "objectId", objectId, "parameterIds", List.of("ParamAngleX")));
        assertEquals(true, afterRead.get("ok"), afterRead.toString());
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> filteredParams = (List<Map<String, Object>>) afterRead.get("parameters");
        assertEquals(1, filteredParams.size());
        assertEquals("ParamAngleX", filteredParams.get(0).get("parameterId"));
        assertEquals("SNS_CURVE", filteredParams.get(0).get("method"));
        assertEquals(3, filteredParams.get(0).get("insertPointCount"));
        assertEquals(1.0f, ((Number) filteredParams.get(0).get("angleScale")).floatValue());
    }

    @Test
    void noActiveModelMapsToNoActiveModelErrorOnReadAndApply() {
        final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> {
            throw new AssertionError("Unexpected facade call: " + name);
        });
        final McpToolCatalog tools = new McpParameterInterpolationDomain(
                        facade, new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new McpStoredAuthoringDomain.NoModel();
                        })
                .tools();

        @SuppressWarnings("unchecked")
        final Map<String, Object> readResult = (Map<String, Object>)
                tools.call(McpParameterInterpolationDomain.READ, Map.of("kind", "art_mesh", "objectId", "mesh-1"))
                        .get("structuredContent");
        assertEquals(false, readResult.get("ok"));
        assertEquals("NO_ACTIVE_MODEL", readResult.get("error"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> applyResult = (Map<String, Object>) tools.call(
                        McpParameterInterpolationDomain.APPLY,
                        Map.of(
                                "operations",
                                List.of(Map.of(
                                        "kind",
                                        "art_mesh",
                                        "objectId",
                                        "mesh-1",
                                        "parameterId",
                                        "ParamAngleX",
                                        "method",
                                        "ELLIPSE"))))
                .get("structuredContent");
        assertEquals(false, applyResult.get("ok"));
        assertEquals("NO_ACTIVE_MODEL", applyResult.get("error"));
    }

    @Test
    void multiTargetReadAndMixedTargetBatchApplyUseSingleTransaction() {
        final var f = new Fixture();
        final var ops = List.of(
                Map.of(
                        "kind", "art_mesh",
                        "objectId", "mesh-1",
                        "parameterId", "ParamAngleX",
                        "method", "ELLIPSE",
                        "insertPointCount", 2),
                Map.of(
                        "kind", "warp_deformer",
                        "objectId", "warp-1",
                        "parameterId", "ParamAngleX",
                        "method", "SNS_CURVE",
                        "insertPointCount", 1),
                Map.of(
                        "kind",
                        "rotation_deformer",
                        "objectId",
                        "rot-1",
                        "axes",
                        List.of(
                                Map.of("parameterId", "ParamAngleX", "method", "ELLIPSE", "insertPointCount", 1),
                                Map.of("parameterId", "ParamAngleY", "method", "SNS_CURVE", "insertPointCount", 2))));
        final var applied = f.call(McpParameterInterpolationDomain.APPLY, Map.of("operations", ops));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(3, applied.get("appliedCount"));
        assertEquals(1, f.transactions);
        assertEquals(2, f.singleWriteCalls);
        assertEquals(1, f.batchWriteCalls);

        final var multiRead = f.call(
                McpParameterInterpolationDomain.READ,
                Map.of(
                        "targets",
                        List.of(
                                Map.of("kind", "art_mesh", "objectId", "mesh-1"),
                                Map.of("kind", "warp_deformer", "objectId", "warp-1"),
                                Map.of("kind", "rotation_deformer", "objectId", "rot-1"))));
        assertEquals(true, multiRead.get("ok"), multiRead.toString());
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> objects = (List<Map<String, Object>>) multiRead.get("objects");
        assertEquals(3, objects.size());
        assertEquals(
                List.of("art_mesh", "warp_deformer", "rotation_deformer"),
                objects.stream().map(o -> o.get("kind")).toList());
    }

    @Test
    void failedOperationRollsBackEntireTransaction() {
        final var f = new Fixture();
        f.failOnTarget = ParameterBindingTarget.warpDeformer(new DeformerId("warp-1"));
        final var ops = List.of(
                Map.of(
                        "kind", "art_mesh",
                        "objectId", "mesh-1",
                        "parameterId", "ParamAngleX",
                        "method", "ELLIPSE",
                        "insertPointCount", 2),
                Map.of(
                        "kind", "warp_deformer",
                        "objectId", "warp-1",
                        "parameterId", "ParamAngleX",
                        "method", "SNS_CURVE",
                        "insertPointCount", 1));
        final var result = f.call(McpParameterInterpolationDomain.APPLY, Map.of("operations", ops));
        assertEquals(false, result.get("ok"));
        assertEquals("ROLLED_BACK", result.get("transactionOutcome"));
        // Prior op on mesh-1 must have been rolled back.
        final var meshAfter = f.interpolations.get(new Fixture.Key(
                ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")), new ParameterId("ParamAngleX")));
        assertEquals(LINEAR, meshAfter);
    }

    @Test
    void rejectsStaleDocumentAndInvalidOperationPayloads() {
        final var f = new Fixture();
        final var stale = f.call(
                McpParameterInterpolationDomain.READ,
                Map.of("documentId", "wrong-doc", "kind", "art_mesh", "objectId", "mesh-1"));
        assertEquals(false, stale.get("ok"));
        assertEquals("STALE_STATE", stale.get("error"));

        final var conflicting = f.call(
                McpParameterInterpolationDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh-1",
                                "parameterId",
                                "ParamAngleX",
                                "method",
                                "ELLIPSE",
                                "axes",
                                List.of(Map.of("parameterId", "ParamAngleX", "method", "ELLIPSE"))))));
        assertEquals(false, conflicting.get("ok"));
        assertEquals("INVALID_ARGUMENT", conflicting.get("error"));

        final var duplicateAxes = f.call(
                McpParameterInterpolationDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh-1",
                                "axes",
                                List.of(
                                        Map.of("parameterId", "ParamAngleX", "method", "ELLIPSE"),
                                        Map.of("parameterId", "ParamAngleX", "method", "LINEAR"))))));
        assertEquals(false, duplicateAxes.get("ok"));
        assertEquals("INVALID_ARGUMENT", duplicateAxes.get("error"));
        assertEquals(0, f.transactions);
    }

    @Test
    void blendShapeReadDiagnosticsApplyAndRemoveRouteThroughBlendShapeOperations() {
        final var f = new Fixture();
        final ParameterBindingTarget mesh = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));
        final ParameterId blendId = new ParameterId("ParamBlend");
        f.boundBlendKeys
                .computeIfAbsent(mesh, ignored -> new ArrayList<>())
                .add(new BlendShapeOperations.Key(
                        "ParamBlend-guid",
                        1.0f,
                        new BlendShapeOperations.Form(
                                "form-1", new BlendShapeOperations.Geometry(List.of(new Point2(1f, 2f)), null))));
        f.diagnosticsOverrides.put(
                new Fixture.Key(mesh, blendId),
                new ParameterInterpolationDiagnostics(
                        new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 2, 1.5f),
                        true,
                        true,
                        true,
                        List.of(0.0f, 0.333f, 0.666f, 1.0f)));

        final var read = f.call(McpParameterInterpolationDomain.READ, Map.of("kind", "art_mesh", "objectId", "mesh-1"));
        assertEquals(true, read.get("ok"), read.toString());
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        assertEquals(
                List.of("ParamAngleX", "ParamAngleY", "ParamBlend"),
                params.stream().map(r -> r.get("parameterId")).toList());
        assertEquals("NORMAL", params.get(0).get("parameterType"));
        final Map<String, Object> blendRow = params.get(2);
        assertEquals("BLEND_SHAPE", blendRow.get("parameterType"));
        assertEquals("ELLIPSE", blendRow.get("method"));
        assertEquals(true, blendRow.get("enabled"));
        assertEquals(true, blendRow.get("illegal"));
        assertEquals(true, blendRow.get("containsIllegal"));
        assertEquals(List.of(0.0f, 0.333f, 0.666f, 1.0f), blendRow.get("extendedKeys"));

        // Author BlendShape extended interpolation via apply
        final var applied = f.call(
                McpParameterInterpolationDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh-1",
                                "parameterId",
                                "ParamBlend",
                                "method",
                                "SNS_CURVE",
                                "insertPointCount",
                                3,
                                "angleScale",
                                1.25))));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(1, f.blendWriteCalls);
        assertEquals(
                new ParameterInterpolation(ParameterInterpolation.Method.SNS_CURVE, 3, 1.25f),
                f.interpolations.get(new Fixture.Key(mesh, blendId)));

        // Remove BlendShape extended interpolation via apply (remove: true)
        final var removed = f.call(
                McpParameterInterpolationDomain.APPLY,
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh-1",
                                "parameterId",
                                "ParamBlend",
                                "remove",
                                true))));
        assertEquals(true, removed.get("ok"), removed.toString());
        assertEquals(1, f.blendRemoveCalls);
        assertEquals(LINEAR, f.interpolations.get(new Fixture.Key(mesh, blendId)));
    }

    @Test
    void readOpensReadScopeAndUsesDirectTargetBindingsWithoutParameterScan() {
        final var f = new Fixture();
        final var read = f.call(
                McpParameterInterpolationDomain.READ,
                Map.of(
                        "targets",
                        List.of(
                                Map.of("kind", "art_mesh", "objectId", "mesh-1"),
                                Map.of("kind", "warp_deformer", "objectId", "warp-1"),
                                Map.of("kind", "rotation_deformer", "objectId", "rot-1"))));
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(1, f.openReadScopeCalls, "read() must open a single ReadScope");
        assertEquals(1, f.closeReadScopeCalls, "read() must close the ReadScope");
        assertEquals(0, f.paramBindingReadCalls, "read() must not call Parameter.getParameterBindings()");
        assertEquals(3, f.targetBindingReadCalls, "read() must query each target once via object-level bindings");

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> objects = (List<Map<String, Object>>) read.get("objects");
        assertEquals(3, objects.size());
        for (final Map<String, Object> objectRow : objects) {
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> params = (List<Map<String, Object>>) objectRow.get("parameters");
            assertEquals(
                    List.of("ParamAngleX", "ParamAngleY"),
                    params.stream().map(r -> r.get("parameterId")).toList());
            assertEquals("NORMAL", params.get(0).get("parameterType"));
            assertEquals(3, params.get(0).get("keyCount"));
            assertEquals("LINEAR", params.get(0).get("method"));
            assertEquals(0, params.get(0).get("insertPointCount"));
            assertEquals(1.0f, ((Number) params.get(0).get("angleScale")).floatValue());
            assertEquals(false, params.get(0).get("enabled"));
            assertEquals(false, params.get(0).get("illegal"));
            assertEquals(false, params.get(0).get("containsIllegal"));
            assertEquals(List.of(), params.get(0).get("extendedKeys"));
        }
    }

    @Test
    void readBlendShapeKeyCountUsesMetadataWithoutCallingSnapshot() {
        final var f = new Fixture();
        final ParameterBindingTarget meshTarget = ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1"));
        f.boundBlendKeys.put(
                meshTarget,
                List.of(
                        new BlendShapeOperations.Key(
                                "ParamBlend-guid",
                                0.5f,
                                new BlendShapeOperations.Form(
                                        "f1", new BlendShapeOperations.Geometry(List.of(new Point2(0f, 0f)), null))),
                        new BlendShapeOperations.Key(
                                "ParamBlend-guid",
                                1.0f,
                                new BlendShapeOperations.Form(
                                        "f2", new BlendShapeOperations.Geometry(List.of(new Point2(1f, 1f)), null)))));

        final var read = f.call(McpParameterInterpolationDomain.READ, Map.of("kind", "art_mesh", "objectId", "mesh-1"));
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(0, f.blendSnapshotCalls, "interpolation.read must never call blendShapes.snapshot()");
        assertEquals(1, f.blendMetadataCalls, "interpolation.read must call blendShapes.metadata() once per object");

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> params = (List<Map<String, Object>>) read.get("parameters");
        final Map<String, Object> blendRow = params.stream()
                .filter(p -> "ParamBlend".equals(p.get("parameterId")))
                .findFirst()
                .orElseThrow();
        assertEquals("BLEND_SHAPE", blendRow.get("parameterType"));
        assertEquals(3, blendRow.get("keyCount"), "keyCount should be 2 nonzero keys + 1 implicit base key");
    }

    private static final class Fixture {
        record Key(ParameterBindingTarget target, ParameterId parameterId) {}

        final Map<Key, ParameterInterpolation> interpolations = new LinkedHashMap<>();
        final Map<Key, ParameterInterpolationDiagnostics> diagnosticsOverrides = new LinkedHashMap<>();
        final Map<ParameterBindingTarget, List<BlendShapeOperations.Key>> boundBlendKeys = new LinkedHashMap<>();
        ParameterBindingTarget failOnTarget;
        int transactions;
        int revision;
        int singleWriteCalls;
        int batchWriteCalls;
        int blendWriteCalls;
        int blendRemoveCalls;
        int blendSnapshotCalls;
        int blendMetadataCalls;
        int openReadScopeCalls;
        int closeReadScopeCalls;
        int paramBindingReadCalls;
        int targetBindingReadCalls;
        final McpToolCatalog tools;

        static String objectIdFor(final String kind) {
            return switch (kind) {
                case "art_mesh" -> "mesh-1";
                case "warp_deformer" -> "warp-1";
                case "rotation_deformer" -> "rot-1";
                default -> throw new IllegalArgumentException(kind);
            };
        }

        Fixture() {
            final List<ParameterBindingTarget> targets = List.of(
                    ParameterBindingTarget.artMesh(new ArtMeshId("mesh-1")),
                    ParameterBindingTarget.warpDeformer(new DeformerId("warp-1")),
                    ParameterBindingTarget.rotationDeformer(new DeformerId("rot-1")));
            final List<ParameterId> ordinaryIds =
                    List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"));
            for (ParameterBindingTarget target : targets) {
                for (ParameterId pid : ordinaryIds) {
                    interpolations.put(new Key(target, pid), LINEAR);
                }
            }

            final Parameter paramX = makeParam("ParamAngleX", ParameterType.NORMAL, targets);
            final Parameter paramY = makeParam("ParamAngleY", ParameterType.NORMAL, targets);
            final Parameter blend = makeParam("ParamBlend", ParameterType.BLEND_SHAPE, targets);
            final List<Parameter> allParams = List.of(paramX, paramY, blend);

            final Map<ParameterBindingTarget, List<ParameterBinding>> bindingsByTarget = new LinkedHashMap<>();
            for (final ParameterBindingTarget target : targets) {
                final List<ParameterBinding> targetBindings = new ArrayList<>();
                for (final ParameterId pid : ordinaryIds) {
                    targetBindings.add(new ParameterBinding(
                            target,
                            pid,
                            ParameterBindingFamily.KEYFORM_GRID,
                            List.of(
                                    new ParameterBindingPoint(new ParameterBindingPointId(pid.value() + "-p0"), -30f),
                                    new ParameterBindingPoint(new ParameterBindingPointId(pid.value() + "-p1"), 0f),
                                    new ParameterBindingPoint(new ParameterBindingPointId(pid.value() + "-p2"), 30f))));
                }
                bindingsByTarget.put(target, List.copyOf(targetBindings));
            }

            final Drawables drawables = proxy(Drawables.class, (name, args) -> switch (name) {
                case "find" -> {
                    final ArtMeshId id = (ArtMeshId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.artMesh(id);
                    yield proxy(Drawable.class, (m, a) -> {
                        if ("getParameterBindings".equals(m)) {
                            targetBindingReadCalls++;
                            return bindingsByTarget.getOrDefault(target, List.of());
                        }
                        throw new AssertionError(m);
                    });
                }
                default -> throw new AssertionError(name);
            });

            final Deformers deformers = proxy(Deformers.class, (name, args) -> switch (name) {
                case "find" -> {
                    final DeformerId id = (DeformerId) args[0];
                    yield proxy(Deformer.class, (m, a) -> {
                        if ("getParameterBindings".equals(m)) {
                            targetBindingReadCalls++;
                            final List<ParameterBinding> combined = new ArrayList<>();
                            combined.addAll(
                                    bindingsByTarget.getOrDefault(ParameterBindingTarget.warpDeformer(id), List.of()));
                            combined.addAll(bindingsByTarget.getOrDefault(
                                    ParameterBindingTarget.rotationDeformer(id), List.of()));
                            return List.copyOf(combined);
                        }
                        throw new AssertionError(m);
                    });
                }
                default -> throw new AssertionError(name);
            });

            final Parameters parameters = proxy(Parameters.class, (name, args) -> switch (name) {
                case "all" -> allParams;
                case "find" ->
                    allParams.stream()
                            .filter(p -> p.id().equals(args[0]))
                            .findFirst()
                            .orElseThrow();
                default -> throw new AssertionError(name);
            });

            final ParameterBindingBatchOperations batchOps =
                    proxy(ParameterBindingBatchOperations.class, (name, args) -> {
                        if ("setInterpolations".equals(name)) {
                            final ParameterBindingTarget target = (ParameterBindingTarget) args[0];
                            if (target.equals(failOnTarget)) {
                                throw new IllegalStateException("Injected failure on " + target.id());
                            }
                            @SuppressWarnings("unchecked")
                            final Map<ParameterId, ParameterInterpolation> axes =
                                    (Map<ParameterId, ParameterInterpolation>) args[1];
                            batchWriteCalls++;
                            axes.forEach((pid, interp) -> interpolations.put(new Key(target, pid), interp));
                            return null;
                        }
                        throw new AssertionError(name);
                    });

            final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "openReadScope" -> {
                    openReadScopeCalls++;
                    yield (CubismModel.ReadScope) () -> closeReadScopeCalls++;
                }
                case "parameters" -> parameters;
                case "drawables" -> drawables;
                case "deformers" -> deformers;
                case "parameterBindingBatch" -> batchOps;
                case "parameterBindings" -> {
                    final ParameterId pid = (ParameterId) args[0];
                    yield proxy(ParameterBindingOperations.class, (method, values) -> switch (method) {
                        case "interpolation" ->
                            interpolations.getOrDefault(new Key((ParameterBindingTarget) values[0], pid), LINEAR);
                        case "interpolationDiagnostics" -> {
                            final ParameterInterpolation settings = interpolations.getOrDefault(
                                    new Key((ParameterBindingTarget) values[0], pid), LINEAR);
                            yield new ParameterInterpolationDiagnostics(
                                    settings,
                                    false,
                                    false,
                                    settings.method() != ParameterInterpolation.Method.LINEAR
                                            && settings.insertPointCount() > 0,
                                    List.of());
                        }
                        case "blendShapes" -> {
                            final ParameterBindingTarget target = (ParameterBindingTarget) values[0];
                            yield proxy(BlendShapeOperations.class, (bsMethod, bsArgs) -> switch (bsMethod) {
                                case "snapshot" -> {
                                    blendSnapshotCalls++;
                                    yield new BlendShapeOperations.Snapshot(
                                            target.id(),
                                            new BlendShapeOperations.Form(
                                                    "base",
                                                    new BlendShapeOperations.Geometry(
                                                            List.of(new Point2(0f, 0f)), null)),
                                            boundBlendKeys.getOrDefault(target, List.of()),
                                            List.of());
                                }
                                case "metadata" -> {
                                    blendMetadataCalls++;
                                    final List<BlendShapeOperations.KeyMetadata> keyMeta =
                                            boundBlendKeys.getOrDefault(target, List.of()).stream()
                                                    .map(k -> new BlendShapeOperations.KeyMetadata(
                                                            k.parameterGuid(),
                                                            k.value(),
                                                            k.form().formGuid()))
                                                    .toList();
                                    yield new BlendShapeOperations.Metadata(target.id(), "base", keyMeta, List.of());
                                }
                                case "interpolation" -> interpolations.getOrDefault(new Key(target, pid), LINEAR);
                                case "interpolationDiagnostics" -> {
                                    final Key k = new Key(target, pid);
                                    if (diagnosticsOverrides.containsKey(k)) {
                                        yield diagnosticsOverrides.get(k);
                                    }
                                    final ParameterInterpolation settings = interpolations.getOrDefault(k, LINEAR);
                                    yield new ParameterInterpolationDiagnostics(
                                            settings,
                                            false,
                                            false,
                                            settings.method() != ParameterInterpolation.Method.LINEAR
                                                    && settings.insertPointCount() > 0,
                                            List.of());
                                }
                                case "setInterpolation" -> {
                                    if (target.equals(failOnTarget)) {
                                        throw new IllegalStateException("Injected failure on " + target.id());
                                    }
                                    singleWriteCalls++;
                                    blendWriteCalls++;
                                    interpolations.put(new Key(target, pid), (ParameterInterpolation) bsArgs[0]);
                                    diagnosticsOverrides.remove(new Key(target, pid));
                                    yield null;
                                }
                                case "removeInterpolation" -> {
                                    if (target.equals(failOnTarget)) {
                                        throw new IllegalStateException("Injected failure on " + target.id());
                                    }
                                    singleWriteCalls++;
                                    blendRemoveCalls++;
                                    interpolations.put(new Key(target, pid), LINEAR);
                                    diagnosticsOverrides.remove(new Key(target, pid));
                                    yield null;
                                }
                                default -> throw new AssertionError(bsMethod);
                            });
                        }
                        case "setInterpolation" -> {
                            final ParameterBindingTarget target = (ParameterBindingTarget) values[0];
                            if (target.equals(failOnTarget)) {
                                throw new IllegalStateException("Injected failure on " + target.id());
                            }
                            singleWriteCalls++;
                            interpolations.put(new Key(target, pid), (ParameterInterpolation) values[1]);
                            yield null;
                        }
                        default -> throw new AssertionError(method);
                    });
                }
                default -> throw new AssertionError(name);
            });

            final AuthoringTransactionService service = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    transactions++;
                    final Map<Key, ParameterInterpolation> snapshot = new LinkedHashMap<>(interpolations);
                    final var beforeHistory = history();
                    try {
                        final T value = work.run();
                        revision++;
                        return AuthoringTransactionResult.committed(
                                value,
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.of("entry")));
                    } catch (Exception failure) {
                        interpolations.clear();
                        interpolations.putAll(snapshot);
                        return AuthoringTransactionResult.rolledBack(
                                new AuthoringTransactionReceipt(
                                        "tx", options.label(), beforeHistory, history(), Optional.empty()),
                                "test.rollback");
                    }
                }
            };
            final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> service);
            tools = new McpParameterInterpolationDomain(
                            facade,
                            new McpExecutionBridge(new FakeDirectUiScheduler()),
                            () -> new McpStoredAuthoringDomain.Context(
                                    model, Map.of("documentId", "document", "modelId", "model", "revision", revision)))
                    .tools();
        }

        private Parameter makeParam(
                final String id, final ParameterType type, final List<ParameterBindingTarget> targets) {
            final ParameterId paramId = new ParameterId(id);
            final ParameterBindingFamily family = type == ParameterType.BLEND_SHAPE
                    ? ParameterBindingFamily.BLEND_SHAPE
                    : ParameterBindingFamily.KEYFORM_GRID;
            final List<ParameterBinding> bindings = targets.stream()
                    .map(target -> new ParameterBinding(
                            target,
                            paramId,
                            family,
                            List.of(
                                    new ParameterBindingPoint(new ParameterBindingPointId(id + "-p0"), -30f),
                                    new ParameterBindingPoint(new ParameterBindingPointId(id + "-p1"), 0f),
                                    new ParameterBindingPoint(new ParameterBindingPointId(id + "-p2"), 30f))))
                    .toList();
            return proxy(Parameter.class, (name, args) -> switch (name) {
                case "id" -> paramId;
                case "guid" -> id + "-guid";
                case "type" -> type;
                case "getParameterBindings" -> {
                    paramBindingReadCalls++;
                    yield bindings;
                }
                default -> throw new AssertionError(name);
            });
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
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (proxy, method, args) -> body.apply(method.getName(), args));
    }
}
