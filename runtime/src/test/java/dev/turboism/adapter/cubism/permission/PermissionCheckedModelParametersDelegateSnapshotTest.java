package dev.turboism.adapter.cubism.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link PermissionCheckedModelParametersDelegate} uses direct object-level binding
 * snapshots for batch operations ({@code invert}, {@code transfer}, {@code transferClamped},
 * {@code transferMorphClamped}) and in-source-batch single-target snapshots across all target
 * families without triggering {@code parameters().all()} scans.
 */
final class PermissionCheckedModelParametersDelegateSnapshotTest {

    @Test
    void batchOperationsInSourceBatchQueryOnlyTargetObjectsWithoutScanningAllParameters() {
        final List<CubismOperation> confirmedOperations = new ArrayList<>();
        final PermissionCheckedFacadeSupport facade = recordingFacadeSupport(true, confirmedOperations);
        final BindingFixture fixture = new BindingFixture(120);
        final CubismModel model = new PermissionCheckedModel(facade, fixture.model);
        final ParameterBindingBatchOperations batch = model.parameterBindingBatch();

        final List<ParameterBindingTarget> allTargetTypes = List.of(
                ParameterBindingTarget.artMesh(new ArtMeshId("Mesh1")),
                ParameterBindingTarget.artPath(new ArtPathId("Path1")),
                ParameterBindingTarget.warpDeformer(new DeformerId("Warp1")),
                ParameterBindingTarget.rotationDeformer(new DeformerId("Rot1")),
                ParameterBindingTarget.glue(new GlueId("Glue1")),
                ParameterBindingTarget.part(new PartId("Part1")),
                ParameterBindingTarget.alias(new AliasId("Alias1")));

        batch.invert(allTargetTypes);
        assertEquals(0, fixture.parametersAllCalls.get(), "invert must not call parameters().all()");
        assertEquals(0, fixture.parameterBindingCalls.get(), "invert must not call Parameter.getParameterBindings()");
        assertEquals(allTargetTypes.size() * 2, fixture.targetBindingCalls.get(), "before + after snapshot per target");
        assertEquals(List.of(CubismOperation.INVERT_PARAMETER_BINDINGS), confirmedOperations);

        fixture.resetCounters();
        confirmedOperations.clear();

        final ParameterBindingTransferPlan plan = new ParameterBindingTransferPlan(
                new ParameterId("Param0"),
                new ParameterId("Param1"),
                List.of(
                        ParameterBindingTarget.warpDeformer(new DeformerId("Warp1")),
                        ParameterBindingTarget.rotationDeformer(new DeformerId("Rot1")),
                        ParameterBindingTarget.glue(new GlueId("Glue1"))),
                false);

        batch.transfer(plan);
        batch.transferClamped(plan);
        batch.transferMorphClamped(plan);

        assertEquals(0, fixture.parametersAllCalls.get(), "transfer variants must not call parameters().all()");
        assertEquals(
                0,
                fixture.parameterBindingCalls.get(),
                "transfer variants must not call Parameter.getParameterBindings()");
        // 3 operations * 2 snapshots (before + after) * 3 targets = 18 target reads (instead of 3 * 2 * 120 = 720).
        assertEquals(18, fixture.targetBindingCalls.get());
        assertEquals(
                List.of(
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                        CubismOperation.TRANSFER_PARAMETER_BINDINGS),
                confirmedOperations);
    }

    @Test
    void singleTargetBindInSourceBatchUsesDirectLookupForDeformersAndGlue() {
        final List<CubismOperation> confirmedOperations = new ArrayList<>();
        final PermissionCheckedFacadeSupport facade = recordingFacadeSupport(true, confirmedOperations);
        final BindingFixture fixture = new BindingFixture(60);
        final CubismModel model = new PermissionCheckedModel(facade, fixture.model);
        final ParameterId paramId = new ParameterId("Param0");
        final ParameterBindingOperations ops = model.parameterBindings(paramId);

        final List<ParameterBindingTarget> targets = List.of(
                ParameterBindingTarget.warpDeformer(new DeformerId("Warp1")),
                ParameterBindingTarget.rotationDeformer(new DeformerId("Rot1")),
                ParameterBindingTarget.glue(new GlueId("Glue1")));
        final List<ParameterBindingPoint> points = List.of(
                new ParameterBindingPoint(new ParameterBindingPointId("p0"), -1f),
                new ParameterBindingPoint(new ParameterBindingPointId("p1"), 1f));

        for (final ParameterBindingTarget target : targets) {
            ops.bind(target, points);
        }

        assertEquals(0, fixture.parametersAllCalls.get());
        assertEquals(0, fixture.parameterBindingCalls.get(), "in-source-batch bind must not scan parameter bindings");
        assertEquals(targets.size() * 2, fixture.targetBindingCalls.get(), "before + after direct lookup per target");
        assertEquals(targets.size(), confirmedOperations.size());
        assertTrue(confirmedOperations.stream().allMatch(op -> op == CubismOperation.BIND_PARAMETER));
    }

    private static final class BindingFixture {
        final AtomicInteger parametersAllCalls = new AtomicInteger();
        final AtomicInteger parameterBindingCalls = new AtomicInteger();
        final AtomicInteger targetBindingCalls = new AtomicInteger();
        final Map<ParameterBindingTarget, List<ParameterBinding>> bindingsByTarget = new LinkedHashMap<>();
        final CubismModel model;
        private int mutationCounter;

        BindingFixture(final int parameterCount) {
            final List<Parameter> allParams = new ArrayList<>(parameterCount);
            for (int i = 0; i < parameterCount; i++) {
                final ParameterId id = new ParameterId("Param" + i);
                allParams.add(proxy(Parameter.class, (name, args) -> switch (name) {
                    case "id" -> id;
                    case "getParameterBindings" -> {
                        parameterBindingCalls.incrementAndGet();
                        yield List.of();
                    }
                    default -> throw new AssertionError("Unexpected Parameter call: " + name);
                }));
            }

            final Parameters parameters = proxy(Parameters.class, (name, args) -> switch (name) {
                case "all" -> {
                    parametersAllCalls.incrementAndGet();
                    yield List.copyOf(allParams);
                }
                case "find" ->
                    allParams.stream()
                            .filter(p -> p.id().equals(args[0]))
                            .findFirst()
                            .orElseThrow();
                default -> throw new AssertionError("Unexpected Parameters call: " + name);
            });

            final Drawables drawables = proxy(Drawables.class, (name, args) -> switch (name) {
                case "find" -> {
                    final ArtMeshId id = (ArtMeshId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.artMesh(id);
                    yield proxy(Drawable.class, (m, a) -> "getParameterBindings".equals(m) ? readTarget(target) : id);
                }
                default -> throw new AssertionError("Unexpected Drawables call: " + name);
            });

            final ArtPaths artPaths = proxy(ArtPaths.class, (name, args) -> switch (name) {
                case "find" -> {
                    final ArtPathId id = (ArtPathId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.artPath(id);
                    yield proxy(ArtPath.class, (m, a) -> "getParameterBindings".equals(m) ? readTarget(target) : id);
                }
                default -> throw new AssertionError("Unexpected ArtPaths call: " + name);
            });

            final Deformers deformers = proxy(Deformers.class, (name, args) -> switch (name) {
                case "find" -> {
                    final DeformerId id = (DeformerId) args[0];
                    yield proxy(Deformer.class, (m, a) -> {
                        if ("getParameterBindings".equals(m)) {
                            targetBindingCalls.incrementAndGet();
                            final List<ParameterBinding> combined = new ArrayList<>();
                            combined.addAll(
                                    bindingsByTarget.getOrDefault(ParameterBindingTarget.warpDeformer(id), List.of()));
                            combined.addAll(bindingsByTarget.getOrDefault(
                                    ParameterBindingTarget.rotationDeformer(id), List.of()));
                            return List.copyOf(combined);
                        }
                        return id;
                    });
                }
                default -> throw new AssertionError("Unexpected Deformers call: " + name);
            });

            final Glues glues = proxy(Glues.class, (name, args) -> switch (name) {
                case "find" -> {
                    final GlueId id = (GlueId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.glue(id);
                    yield proxy(Glue.class, (m, a) -> "getParameterBindings".equals(m) ? readTarget(target) : id);
                }
                default -> throw new AssertionError("Unexpected Glues call: " + name);
            });

            final Parts parts = proxy(Parts.class, (name, args) -> switch (name) {
                case "find" -> {
                    final PartId id = (PartId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.part(id);
                    yield proxy(Part.class, (m, a) -> "getParameterBindings".equals(m) ? readTarget(target) : id);
                }
                default -> throw new AssertionError("Unexpected Parts call: " + name);
            });

            final Aliases aliases = proxy(Aliases.class, (name, args) -> switch (name) {
                case "find" -> {
                    final AliasId id = (AliasId) args[0];
                    final ParameterBindingTarget target = ParameterBindingTarget.alias(id);
                    yield proxy(Alias.class, (m, a) -> "getParameterBindings".equals(m) ? readTarget(target) : id);
                }
                default -> throw new AssertionError("Unexpected Aliases call: " + name);
            });

            final ParameterBindingBatchOperations batchOps =
                    proxy(ParameterBindingBatchOperations.class, (name, args) -> switch (name) {
                        case "invert" -> {
                            @SuppressWarnings("unchecked")
                            final List<ParameterBindingTarget> targets = (List<ParameterBindingTarget>) args[0];
                            mutateTargets(targets, new ParameterId("Param0"));
                            yield null;
                        }
                        case "transfer", "transferClamped", "transferMorphClamped" -> {
                            final ParameterBindingTransferPlan plan = (ParameterBindingTransferPlan) args[0];
                            mutateTargets(plan.targets(), plan.targetParameterId());
                            yield null;
                        }
                        default -> throw new AssertionError("Unexpected batch call: " + name);
                    });

            this.model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "id" -> new ModelId("ModelBench");
                case "parameters" -> parameters;
                case "drawables" -> drawables;
                case "artPaths" -> artPaths;
                case "deformers" -> deformers;
                case "glues" -> glues;
                case "parts" -> parts;
                case "aliases" -> aliases;
                case "parameterBindingBatch" -> batchOps;
                case "parameterBindings" -> {
                    final ParameterId paramId = (ParameterId) args[0];
                    yield proxy(ParameterBindingOperations.class, (m, a) -> {
                        if ("bind".equals(m)) {
                            final ParameterBindingTarget target = (ParameterBindingTarget) a[0];
                            mutateTargets(List.of(target), paramId);
                            return null;
                        }
                        throw new AssertionError("Unexpected ParameterBindingOperations call: " + m);
                    });
                }
                default -> throw new AssertionError("Unexpected CubismModel call: " + name);
            });
        }

        private List<ParameterBinding> readTarget(final ParameterBindingTarget target) {
            targetBindingCalls.incrementAndGet();
            return List.copyOf(bindingsByTarget.getOrDefault(target, List.of()));
        }

        private void mutateTargets(final List<ParameterBindingTarget> targets, final ParameterId paramId) {
            final int step = ++mutationCounter;
            for (final ParameterBindingTarget target : targets) {
                bindingsByTarget.put(
                        target,
                        List.of(new ParameterBinding(
                                target,
                                paramId,
                                ParameterBindingFamily.KEYFORM_GRID,
                                List.of(new ParameterBindingPoint(
                                        new ParameterBindingPointId("pt-" + step), (float) step)))));
            }
        }

        void resetCounters() {
            parametersAllCalls.set(0);
            parameterBindingCalls.set(0);
            targetBindingCalls.set(0);
        }
    }

    private static PermissionCheckedFacadeSupport recordingFacadeSupport(
            final boolean inSourceBatch, final List<CubismOperation> confirmedOperations) {
        return proxy(PermissionCheckedFacadeSupport.class, (name, args) -> switch (name) {
            case "requireModelRead", "requireModelWrite" -> null;
            case "inSourceBatch" -> inSourceBatch;
            case "runSemantic" -> {
                final CubismOperation op = (CubismOperation) args[0];
                @SuppressWarnings("unchecked")
                final Supplier<Object> state = (Supplier<Object>) args[2];
                final Runnable invocation = (Runnable) args[3];
                final Object before = state.get();
                invocation.run();
                final Object after = state.get();
                if (!Objects.equals(before, after)) {
                    confirmedOperations.add(op);
                }
                yield null;
            }
            case "runVetoGuardedSemantic" -> {
                final CubismOperation op = (CubismOperation) args[1];
                @SuppressWarnings("unchecked")
                final Supplier<Object> state = (Supplier<Object>) args[3];
                final Runnable invocation = (Runnable) args[4];
                final Object before = state.get();
                invocation.run();
                final Object after = state.get();
                if (!Objects.equals(before, after)) {
                    confirmedOperations.add(op);
                }
                yield null;
            }
            case "runSemanticConfirmed" -> {
                final CubismOperation op = (CubismOperation) args[0];
                final Runnable invocation = (Runnable) args[2];
                invocation.run();
                confirmedOperations.add(op);
                yield null;
            }
            default -> throw new AssertionError("Unexpected PermissionCheckedFacadeSupport call: " + name);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, method, args) -> body.apply(method.getName(), args));
    }
}
