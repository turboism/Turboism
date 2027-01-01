package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectBindingReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMorphTargetSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies ReadEpoch / ReadScope shared per-parameter binding indexing, O(1) 7-family target
 * lookup, write invalidation, capability gating, and P=100/N=1000/A=2.5 scaling.
 */
final class EditorObjectBindingIndexTest {

    private static final String M = "cubism.editor-model.";

    @Test
    void parameterBindingsIndexInEpochAndReadScopeIsLinearAndMatchesUnscopedOrderAndBlendShapeOverride() {
        final FakeHost host = buildRichSevenFamilyFixture();
        final VerifiedMemberResolver resolver = resolver(true, true);
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final EditorMorphTargetAccess morphAccess = new EditorMorphTargetAccess(resolver, (id, m) -> {});
        final EditorObjectBindingReadAccess bindingAccess =
                new EditorObjectBindingReadAccess(resolver, morphAccess, core);

        final List<ParameterId> params = List.of(
                new ParameterId("Param0"),
                new ParameterId("Param1"),
                new ParameterId("Param2"),
                new ParameterId("ParamMorphOnly"),
                new ParameterId("ParamUnused"));

        // 1. Unscoped baseline: scans all N objects on every parameter query (O(P * N)).
        host.resetCounters();
        final Map<ParameterId, List<ParameterBinding>> unscoped = new LinkedHashMap<>();
        for (ParameterId param : params) {
            unscoped.put(param, bindingAccess.parameterBindings("session-u", host.modelSource, host.model, param));
        }
        final int totalObjects = host.totalObjects();
        assertEquals(params.size() * totalObjects, host.keyformGridCalls.get());
        final int unscopedMorphCalls = host.morphTargetSetCalls.get();
        assertTrue(unscopedMorphCalls >= params.size() * totalObjects);
        assertEquals(params.size(), host.partsCalls.get());
        assertEquals(params.size(), host.aliasesCalls.get());

        // Verify BLEND_SHAPE overrides KEYFORM_GRID on mesh-0 for Param0.
        final List<ParameterBinding> param0Bindings = unscoped.get(new ParameterId("Param0"));
        assertEquals(7, param0Bindings.size(), "All 7 families bound to Param0 in canonical order");
        assertEquals(ParameterBindingFamily.BLEND_SHAPE, param0Bindings.get(0).family());
        assertEquals(
                ParameterBindingTarget.artMesh(new ArtMeshId("mesh-0")),
                param0Bindings.get(0).target());
        assertEquals(
                ParameterBindingTarget.artPath(new ArtPathId("path-0")),
                param0Bindings.get(1).target());
        assertEquals(
                ParameterBindingTarget.warpDeformer(new DeformerId("warp-0")),
                param0Bindings.get(2).target());
        assertEquals(
                ParameterBindingTarget.rotationDeformer(new DeformerId("rot-0")),
                param0Bindings.get(3).target());
        assertEquals(
                ParameterBindingTarget.glue(new GlueId("glue-0")),
                param0Bindings.get(4).target());
        assertEquals(
                ParameterBindingTarget.part(new PartId("part-0")),
                param0Bindings.get(5).target());
        assertEquals(
                ParameterBindingTarget.alias(new AliasId("alias-0")),
                param0Bindings.get(6).target());
        assertTrue(unscoped.get(new ParameterId("ParamUnused")).isEmpty());

        // 2. HostReadEpoch scoped: O(N) total keyform-grid and morphTargetSet calls across all P queries.
        host.resetCounters();
        final Map<ParameterId, List<ParameterBinding>> inEpoch = new LinkedHashMap<>();
        HostReadEpoch.enter();
        try {
            for (ParameterId param : params) {
                inEpoch.put(param, bindingAccess.parameterBindings("session-e", host.modelSource, host.model, param));
            }
        } finally {
            HostReadEpoch.exit();
        }
        assertEquals(totalObjects, host.keyformGridCalls.get(), "HostReadEpoch must scan keyform-grid once per object");
        assertEquals(
                unscopedMorphCalls,
                host.morphTargetSetCalls.get() * params.size(),
                "HostReadEpoch must reduce morphTargetSet calls by exact factor P");
        assertEquals(1, host.partsCalls.get());
        assertEquals(1, host.aliasesCalls.get());
        assertEquals(unscoped, inEpoch);

        // 3. Explicit ReadScope: same O(N) guarantee outside HostReadEpoch.
        host.resetCounters();
        final Map<ParameterId, List<ParameterBinding>> inScope = new LinkedHashMap<>();
        try (EditorObjectReadCore.ReadSnapshotScope ignored = core.openReadSnapshotScope()) {
            for (ParameterId param : params) {
                inScope.put(param, bindingAccess.parameterBindings("session-s", host.modelSource, host.model, param));
            }
        }
        assertEquals(totalObjects, host.keyformGridCalls.get(), "ReadScope must scan keyform-grid once per object");
        assertEquals(
                unscopedMorphCalls,
                host.morphTargetSetCalls.get() * params.size(),
                "ReadScope must reduce morphTargetSet calls by exact factor P");
        assertEquals(1, host.partsCalls.get());
        assertEquals(1, host.aliasesCalls.get());
        assertEquals(unscoped, inScope);

        // 4. After closing scope, reads are stateless again (no cross-task caching).
        host.resetCounters();
        bindingAccess.parameterBindings("session-after", host.modelSource, host.model, new ParameterId("Param0"));
        bindingAccess.parameterBindings("session-after", host.modelSource, host.model, new ParameterId("Param1"));
        assertEquals(2 * totalObjects, host.keyformGridCalls.get());
    }

    @Test
    void bindingTargetSourceUsesO1LookupForAllSevenTypesAndInvalidatesOnWrite() {
        final FakeHost host = buildRichSevenFamilyFixture();
        final VerifiedMemberResolver resolver = resolver(true, true);
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final EditorMorphTargetAccess morphAccess = new EditorMorphTargetAccess(resolver, (id, m) -> {});
        final EditorObjectBindingReadAccess bindingAccess =
                new EditorObjectBindingReadAccess(resolver, morphAccess, core);

        final List<ParameterBindingTarget> allTargets = List.of(
                ParameterBindingTarget.artMesh(new ArtMeshId("mesh-0")),
                ParameterBindingTarget.artPath(new ArtPathId("path-0")),
                ParameterBindingTarget.warpDeformer(new DeformerId("warp-0")),
                ParameterBindingTarget.rotationDeformer(new DeformerId("rot-0")),
                ParameterBindingTarget.glue(new GlueId("glue-0")),
                ParameterBindingTarget.part(new PartId("part-0")),
                ParameterBindingTarget.alias(new AliasId("alias-0")));

        host.resetCounters();
        HostReadEpoch.enter();
        try {
            // Look up every target 5 times (simulating multiple axes per object).
            for (int axis = 0; axis < 5; axis++) {
                assertSame(
                        host.artMeshes.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(0)));
                assertSame(
                        host.artPaths.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(1)));
                assertSame(
                        host.deformers.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(2)));
                assertSame(
                        host.deformers.get(1),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(3)));
                assertSame(
                        host.glues.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(4)));
                assertSame(
                        host.parts.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(5)));
                assertSame(
                        host.aliases.get(0),
                        bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(6)));
            }
            assertEquals(1, host.artMeshesCalls.get());
            assertEquals(1, host.artPathsCalls.get());
            assertEquals(1, host.deformersCalls.get());
            assertEquals(1, host.gluesCalls.get());
            assertEquals(1, host.partsCalls.get(), "model-source.parts must be enumerated only once per epoch");
            assertEquals(1, host.aliasesCalls.get(), "model-source.all-aliases must be enumerated only once per epoch");
            assertEquals(host.parts.size(), host.partIdCalls.get(), "Part IDs must be extracted once during map build");
            assertEquals(
                    host.aliases.size(), host.aliasIdCalls.get(), "Alias IDs must be extracted once during map build");

            // Deformer kind mismatch and missing IDs must throw stale (IllegalStateException).
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s1",
                            host.modelSource,
                            host.model,
                            ParameterBindingTarget.rotationDeformer(new DeformerId("warp-0"))));
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s1",
                            host.modelSource,
                            host.model,
                            ParameterBindingTarget.warpDeformer(new DeformerId("rot-0"))));
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s1",
                            host.modelSource,
                            host.model,
                            ParameterBindingTarget.part(new PartId("missing-part"))));
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s1",
                            host.modelSource,
                            host.model,
                            ParameterBindingTarget.alias(new AliasId("missing-alias"))));

            // Populate binding index too, then mutate and trigger HostReadEpoch.noteHostWrite().
            assertEquals(
                    7,
                    bindingAccess
                            .parameterBindings("s1", host.modelSource, host.model, new ParameterId("Param0"))
                            .size());
            host.parts.remove(0);
            host.aliases.remove(0);
            HostReadEpoch.noteHostWrite();

            // After noteHostWrite(), removed targets must be immediately stale and bindings must reflect removal.
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(5)));
            assertThrows(
                    IllegalStateException.class,
                    () -> bindingAccess.bindingTargetSource("s1", host.modelSource, host.model, allTargets.get(6)));
            assertEquals(
                    5,
                    bindingAccess
                            .parameterBindings("s1", host.modelSource, host.model, new ParameterId("Param0"))
                            .size());
            assertTrue(host.partsCalls.get() >= 2, "parts must re-enumerate after noteHostWrite");
            assertTrue(host.aliasesCalls.get() >= 2, "aliases must re-enumerate after noteHostWrite");
        } finally {
            HostReadEpoch.exit();
        }
    }

    @Test
    void missingPartAndAliasCapabilitiesStillThrowUnsupportedOperationInsideReadScope() {
        final FakeHost host = buildRichSevenFamilyFixture();
        final VerifiedMemberResolver resolver50 = resolver(false, false);
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver50, (id, m) -> {}, null);
        final EditorMorphTargetAccess morphAccess = new EditorMorphTargetAccess(resolver50, (id, m) -> {});
        final EditorObjectBindingReadAccess bindingAccess =
                new EditorObjectBindingReadAccess(resolver50, morphAccess, core);

        try (EditorObjectReadCore.ReadSnapshotScope ignored = core.openReadSnapshotScope()) {
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s50", host.modelSource, host.model, ParameterBindingTarget.part(new PartId("part-0"))));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bindingAccess.bindingTargetSource(
                            "s50", host.modelSource, host.model, ParameterBindingTarget.alias(new AliasId("alias-0"))));
        }
    }

    @Test
    void benchmarkP100N1000A2_5DemonstratesOrderOfMagnitudeReductionInReflectionAndLookupWork() {
        final int parameterCount = 100;
        final int objectCount = 1_000;
        final FakeHost host = buildLargeBenchmarkFixture(parameterCount, objectCount);
        final VerifiedMemberResolver resolver = resolver(true, true);
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final EditorMorphTargetAccess morphAccess = new EditorMorphTargetAccess(resolver, (id, m) -> {});
        final EditorObjectBindingReadAccess bindingAccess =
                new EditorObjectBindingReadAccess(resolver, morphAccess, core);

        final List<ParameterId> params = new ArrayList<>(parameterCount);
        for (int p = 0; p < parameterCount; p++) {
            params.add(new ParameterId("Param" + p));
        }

        // Build the 2,500 (A = 2.5 average) target lookups across all 1,000 objects.
        final List<ParameterBindingTarget> targetLookups = new ArrayList<>(2_500);
        for (int i = 0; i < host.allTargets.size(); i++) {
            final int axes = (i % 2 == 0) ? 3 : 2; // average = 2.5
            for (int a = 0; a < axes; a++) {
                targetLookups.add(host.allTargets.get(i));
            }
        }
        assertEquals(2_500, targetLookups.size());

        // Unscoped baseline (before optimization).
        host.resetCounters();
        final long unscopedStart = System.nanoTime();
        int unscopedBindingTotal = 0;
        for (ParameterId p : params) {
            unscopedBindingTotal += bindingAccess
                    .parameterBindings("bench", host.modelSource, host.model, p)
                    .size();
        }
        for (ParameterBindingTarget target : targetLookups) {
            bindingAccess.bindingTargetSource("bench", host.modelSource, host.model, target);
        }
        final long unscopedNanos = System.nanoTime() - unscopedStart;
        final int unscopedKeyformGridCalls = host.keyformGridCalls.get();
        final int unscopedMorphCalls = host.morphTargetSetCalls.get();
        final int unscopedCollectionScans = host.totalCollectionScans();

        // Scoped (HostReadEpoch + O(1) binding & target indexes).
        host.resetCounters();
        final long scopedStart = System.nanoTime();
        int scopedBindingTotal = 0;
        HostReadEpoch.enter();
        try {
            for (ParameterId p : params) {
                scopedBindingTotal += bindingAccess
                        .parameterBindings("bench", host.modelSource, host.model, p)
                        .size();
            }
            for (ParameterBindingTarget target : targetLookups) {
                bindingAccess.bindingTargetSource("bench", host.modelSource, host.model, target);
            }
        } finally {
            HostReadEpoch.exit();
        }
        final long scopedNanos = System.nanoTime() - scopedStart;
        final int scopedKeyformGridCalls = host.keyformGridCalls.get();
        final int scopedMorphCalls = host.morphTargetSetCalls.get();
        final int scopedCollectionScans = host.totalCollectionScans();

        assertEquals(unscopedBindingTotal, scopedBindingTotal);
        assertEquals(parameterCount * objectCount, unscopedKeyformGridCalls);
        assertEquals(objectCount, scopedKeyformGridCalls, "Scoped keyform-grid calls must be O(N), not O(P*N)");
        assertEquals(objectCount, scopedMorphCalls, "Scoped morphTargetSet calls must be O(N), not O(P*N)");
        assertEquals(6, scopedCollectionScans, "Each of the 6 host collections must be enumerated exactly once");
        assertTrue(
                unscopedCollectionScans > 2_500,
                "Unscoped baseline should perform > 2,500 collection scans (got " + unscopedCollectionScans + ")");
        assertTrue(
                scopedNanos < unscopedNanos,
                String.format(
                        "Expected scoped (%.2fms) to beat unscoped (%.2fms)", scopedNanos / 1e6, unscopedNanos / 1e6));

        System.out.printf(
                "EditorObjectBindingIndex benchmark (P=%d, N=%d, A=2.5): "
                        + "keyform-grid %d->%d, morphTargets %d->%d, collectionScans %d->%d, "
                        + "elapsed %.2fms -> %.2fms (%.1fx faster)%n",
                parameterCount,
                objectCount,
                unscopedKeyformGridCalls,
                scopedKeyformGridCalls,
                unscopedMorphCalls,
                scopedMorphCalls,
                unscopedCollectionScans,
                scopedCollectionScans,
                unscopedNanos / 1e6,
                scopedNanos / 1e6,
                unscopedNanos / (double) Math.max(1L, scopedNanos));
    }

    // ---- Test fixture & fake host model ----

    private static FakeHost buildRichSevenFamilyFixture() {
        final FakeHost host = new FakeHost();
        host.addParameter("Param0", "guid-p0");
        host.addParameter("Param1", "guid-p1");
        host.addParameter("Param2", "guid-p2");
        host.addParameter("ParamMorphOnly", "guid-pm");

        // mesh-0 has duplicate keyform entries for Param0 AND a morph target for Param0 (BLEND_SHAPE wins) +
        // ParamMorphOnly.
        final FakeArtMesh mesh0 = host.addArtMesh(
                "mesh-0",
                List.of(
                        new FakeBinding("Param0", List.of(-1F, 0F, 1F)),
                        new FakeBinding("Param0", List.of(-0.5F, 0.5F)),
                        new FakeBinding("Param1", List.of(0F, 1F))));
        mesh0.morphTargets.add(new FakeMorphTarget("guid-p0", 1.0F, "kf-m0-p0"));
        mesh0.morphTargets.add(new FakeMorphTarget("guid-pm", 0.5F, "kf-m0-pm"));

        host.addArtPath("path-0", List.of(new FakeBinding("Param0", List.of(0F, 1F))));
        host.addWarpDeformer(
                "warp-0",
                List.of(new FakeBinding("Param0", List.of(-1F, 1F)), new FakeBinding("Param2", List.of(0F, 1F))));
        host.addRotationDeformer("rot-0", List.of(new FakeBinding("Param0", List.of(-30F, 30F))));
        host.addGlue("glue-0", List.of(new FakeBinding("Param0", List.of(0F, 1F))));
        host.addPart("part-0", List.of(new FakeBinding("Param0", List.of(0F, 1F))));
        host.addAlias("alias-0", List.of(new FakeBinding("Param0", List.of(0F, 1F))));
        return host;
    }

    private static FakeHost buildLargeBenchmarkFixture(final int parameterCount, final int objectCount) {
        final FakeHost host = new FakeHost();
        for (int p = 0; p < parameterCount; p++) {
            host.addParameter("Param" + p, "guid-p" + p);
        }
        // Distribution summing to 1,000 objects across all 7 families:
        // 500 ArtMesh, 100 ArtPath, 150 WarpDeformer, 100 RotationDeformer, 50 Glue, 50 Part, 50 Alias.
        int idx = 0;
        for (int i = 0; i < 500 && idx < objectCount; i++, idx++) {
            host.addArtMesh("mesh-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 100 && idx < objectCount; i++, idx++) {
            host.addArtPath("path-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 150 && idx < objectCount; i++, idx++) {
            host.addWarpDeformer("warp-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 100 && idx < objectCount; i++, idx++) {
            host.addRotationDeformer("rot-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 50 && idx < objectCount; i++, idx++) {
            host.addGlue("glue-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 50 && idx < objectCount; i++, idx++) {
            host.addPart("part-" + i, bindingsFor(idx, parameterCount));
        }
        for (int i = 0; i < 50 && idx < objectCount; i++, idx++) {
            host.addAlias("alias-" + i, bindingsFor(idx, parameterCount));
        }
        return host;
    }

    private static List<FakeBinding> bindingsFor(final int objectIndex, final int parameterCount) {
        final int axes = (objectIndex % 2 == 0) ? 3 : 2;
        final List<FakeBinding> list = new ArrayList<>(axes);
        for (int a = 0; a < axes; a++) {
            list.add(new FakeBinding("Param" + ((objectIndex + a * 7) % parameterCount), List.of(-1F, 0F, 1F)));
        }
        return list;
    }

    private static VerifiedMemberResolver resolver(final boolean withPart, final boolean withAlias) {
        final List<StaticSelector> selectors = new ArrayList<>();
        // Base object-read selectors
        selectors.add(
                method(M + "model-source.all-art-meshes", FakeModelSource.class, "allArtMeshes", "()Ljava/util/List;"));
        selectors.add(
                method(M + "model-source.all-deformers", FakeModelSource.class, "allDeformers", "()Ljava/util/List;"));
        selectors.add(
                method(M + "model-source.all-art-paths", FakeModelSource.class, "allArtPaths", "()Ljava/util/List;"));
        selectors.add(method(M + "model-source.all-glues", FakeModelSource.class, "allGlues", "()Ljava/util/List;"));
        selectors.add(method(M + "model.all-art-meshes", FakeModel.class, "allArtMeshes", "()Ljava/util/List;"));
        selectors.add(method(M + "model.all-deformers", FakeModel.class, "allDeformers", "()Ljava/util/List;"));
        selectors.add(method(M + "model.parameter-set", FakeModel.class, "parameterSet", desc(FakeParameterSet.class)));
        selectors.add(
                method(M + "parameter-set.parameters", FakeParameterSet.class, "parameters", "()Ljava/util/List;"));
        selectors.add(cls(M + "parameter.class", FakeParameter.class));
        selectors.add(method(M + "parameter.id", FakeParameter.class, "id", desc(FakeId.class)));
        selectors.add(method(M + "parameter.source", FakeParameter.class, "source", desc(FakeParameterSource.class)));
        selectors.add(method(M + "parameter-source.guid", FakeParameterSource.class, "guid", desc(FakeGuid.class)));
        selectors.add(cls(M + "art-mesh-source.class", FakeArtMesh.class));
        selectors.add(cls(M + "art-mesh.class", FakeArtMeshInstance.class));
        selectors.add(method(M + "art-mesh.source", FakeArtMeshInstance.class, "source", desc(FakeArtMesh.class)));
        selectors.add(cls(M + "art-path-source.class", FakeArtPath.class));
        selectors.add(cls(M + "warp-source.class", FakeWarpDeformer.class));
        selectors.add(cls(M + "rotation-source.class", FakeRotationDeformer.class));
        selectors.add(cls(M + "warp.class", FakeWarpInstance.class));
        selectors.add(cls(M + "rotation.class", FakeRotationInstance.class));
        selectors.add(cls(M + "deformer.class", FakeDeformerInstance.class));
        selectors.add(
                method(M + "deformer.source", FakeDeformerInstance.class, "source", desc(FakeControllable.class)));
        selectors.add(cls(M + "glue-source.class", FakeGlue.class));
        selectors.add(method(M + "parameter-controllable-source.id", FakeControllable.class, "id", desc(FakeId.class)));
        selectors.add(method(M + "id.value", FakeId.class, "value", "()Ljava/lang/String;"));
        selectors.add(method(M + "guid.value", FakeGuid.class, "value", "()Ljava/lang/String;"));

        // Keyform-grid binding selectors
        selectors.add(method(
                M + "parameter-controllable.keyform-grid",
                FakeControllable.class,
                "keyformGrid",
                desc(FakeKeyformGrid.class)));
        selectors.add(cls(M + "keyform-grid.class", FakeKeyformGrid.class));
        selectors.add(method(M + "keyform-grid.bindings", FakeKeyformGrid.class, "bindings", "()Ljava/util/List;"));
        selectors.add(cls(M + "keyform-binding.class", FakeBinding.class));
        selectors.add(method(M + "keyform-binding.parameter-id", FakeBinding.class, "parameterId", desc(FakeId.class)));
        selectors.add(method(M + "keyform-binding.keys", FakeBinding.class, "keys", "()Ljava/util/List;"));

        // Morph-target selectors
        selectors.add(method(
                M + "parameter-controllable.morph-target-set",
                FakeControllable.class,
                "morphTargetSet",
                desc(FakeMorphTargetSet.class)));
        selectors.add(cls(M + "morph-target-set.class", FakeMorphTargetSet.class));
        selectors.add(method(
                M + "morph-target-set.morph-targets", FakeMorphTargetSet.class, "targets", "()Ljava/util/List;"));
        selectors.add(cls(M + "morph-target.class", FakeMorphTarget.class));
        selectors.add(method(
                M + "morph-target.parameter-guid", FakeMorphTarget.class, "parameterGuid", desc(FakeGuid.class)));
        selectors.add(method(M + "morph-target.key-value", FakeMorphTarget.class, "keyValue", "()F"));
        selectors.add(
                method(M + "morph-target.keyform-guid", FakeMorphTarget.class, "keyformGuid", desc(FakeGuid.class)));
        selectors.add(method(M + "form-guid.value", FakeGuid.class, "value", "()Ljava/lang/String;"));
        selectors.add(method(
                M + "model-source.parameter-source-set",
                FakeModelSource.class,
                "parameterSourceSet",
                desc(FakeParameterSourceSet.class)));
        selectors.add(cls(M + "parameter-source-set.class", FakeParameterSourceSet.class));
        selectors.add(method(
                M + "parameter-source-set.get",
                FakeParameterSourceSet.class,
                "get",
                "(L" + FakeGuid.class.getName().replace('.', '/') + ";)L"
                        + FakeParameterSource.class.getName().replace('.', '/') + ";"));
        selectors.add(method(M + "parameter-source.id", FakeParameterSource.class, "id", desc(FakeId.class)));

        if (withPart) {
            selectors.add(method(M + "model-source.parts", FakeModelSource.class, "parts", "()Ljava/util/List;"));
            selectors.add(cls(M + "part-source.class", FakePart.class));
            selectors.add(method(M + "part-source.id", FakePart.class, "partId", desc(FakeId.class)));
            selectors.add(method(M + "part-source.keyforms", FakePart.class, "keyforms", "()Ljava/util/List;"));
        }
        if (withAlias) {
            selectors.add(
                    method(M + "model-source.all-aliases", FakeModelSource.class, "allAliases", "()Ljava/util/List;"));
            selectors.add(cls(M + "alias-source.class", FakeAlias.class));
        }

        final Set<String> registered = new java.util.HashSet<>();
        for (StaticSelector selector : selectors) {
            registered.add(selector.alias());
        }
        for (String alias : EditorArtPathSelectorContract.READ_ALIASES) {
            if (registered.add(alias)) {
                selectors.add(cls(alias, Object.class));
            }
        }
        for (String alias : EditorMorphTargetSelectorContract.READ_REQUIRED_ALIASES) {
            if (registered.add(alias)) {
                selectors.add(cls(alias, Object.class));
            }
        }

        final Set<String> capabilities = Set.of(
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorParameterBindingReadSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorMorphTargetSelectorContract.READ_CAPABILITY_ID);
        return TestVerifiedResolvers.create(
                "5.3.04",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors,
                FakeHost.class.getClassLoader());
    }

    private static StaticSelector cls(final String alias, final Class<?> type) {
        return StaticSelector.classSelector(alias, type.getName().replace('.', '/'));
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(alias, owner.getName().replace('.', '/'), name, descriptor);
    }

    private static String desc(final Class<?> returnType) {
        return "()L" + returnType.getName().replace('.', '/') + ";";
    }

    static final class FakeHost {
        final AtomicInteger artMeshesCalls = new AtomicInteger();
        final AtomicInteger artPathsCalls = new AtomicInteger();
        final AtomicInteger deformersCalls = new AtomicInteger();
        final AtomicInteger gluesCalls = new AtomicInteger();
        final AtomicInteger partsCalls = new AtomicInteger();
        final AtomicInteger aliasesCalls = new AtomicInteger();
        final AtomicInteger keyformGridCalls = new AtomicInteger();
        final AtomicInteger morphTargetSetCalls = new AtomicInteger();
        final AtomicInteger partIdCalls = new AtomicInteger();
        final AtomicInteger aliasIdCalls = new AtomicInteger();

        final List<FakeArtMesh> artMeshes = new ArrayList<>();
        final List<FakeArtMeshInstance> artMeshInstances = new ArrayList<>();
        final List<FakeArtPath> artPaths = new ArrayList<>();
        final List<FakeControllable> deformers = new ArrayList<>();
        final List<FakeDeformerInstance> deformerInstances = new ArrayList<>();
        final List<FakeGlue> glues = new ArrayList<>();
        final List<FakePart> parts = new ArrayList<>();
        final List<FakeAlias> aliases = new ArrayList<>();
        final List<FakeParameter> parameters = new ArrayList<>();
        final List<ParameterBindingTarget> allTargets = new ArrayList<>();

        final FakeModelSource modelSource = new FakeModelSource(this);
        final FakeModel model = new FakeModel(this);

        void resetCounters() {
            artMeshesCalls.set(0);
            artPathsCalls.set(0);
            deformersCalls.set(0);
            gluesCalls.set(0);
            partsCalls.set(0);
            aliasesCalls.set(0);
            keyformGridCalls.set(0);
            morphTargetSetCalls.set(0);
            partIdCalls.set(0);
            aliasIdCalls.set(0);
        }

        int totalObjects() {
            return artMeshes.size() + artPaths.size() + deformers.size() + glues.size() + parts.size() + aliases.size();
        }

        int totalCollectionScans() {
            return artMeshesCalls.get()
                    + artPathsCalls.get()
                    + deformersCalls.get()
                    + gluesCalls.get()
                    + partsCalls.get()
                    + aliasesCalls.get();
        }

        void addParameter(final String id, final String guid) {
            parameters.add(new FakeParameter(id, guid));
        }

        FakeArtMesh addArtMesh(final String id, final List<FakeBinding> bindings) {
            final FakeArtMesh mesh = new FakeArtMesh(this, id, bindings);
            artMeshes.add(mesh);
            artMeshInstances.add(new FakeArtMeshInstance(mesh));
            allTargets.add(ParameterBindingTarget.artMesh(new ArtMeshId(id)));
            return mesh;
        }

        void addArtPath(final String id, final List<FakeBinding> bindings) {
            artPaths.add(new FakeArtPath(this, id, bindings));
            allTargets.add(ParameterBindingTarget.artPath(new ArtPathId(id)));
        }

        void addWarpDeformer(final String id, final List<FakeBinding> bindings) {
            final FakeWarpDeformer d = new FakeWarpDeformer(this, id, bindings);
            deformers.add(d);
            deformerInstances.add(new FakeWarpInstance(d));
            allTargets.add(ParameterBindingTarget.warpDeformer(new DeformerId(id)));
        }

        void addRotationDeformer(final String id, final List<FakeBinding> bindings) {
            final FakeRotationDeformer d = new FakeRotationDeformer(this, id, bindings);
            deformers.add(d);
            deformerInstances.add(new FakeRotationInstance(d));
            allTargets.add(ParameterBindingTarget.rotationDeformer(new DeformerId(id)));
        }

        void addGlue(final String id, final List<FakeBinding> bindings) {
            glues.add(new FakeGlue(this, id, bindings));
            allTargets.add(ParameterBindingTarget.glue(new GlueId(id)));
        }

        void addPart(final String id, final List<FakeBinding> bindings) {
            parts.add(new FakePart(this, id, bindings));
            allTargets.add(ParameterBindingTarget.part(new PartId(id)));
        }

        void addAlias(final String id, final List<FakeBinding> bindings) {
            aliases.add(new FakeAlias(this, id, bindings));
            allTargets.add(ParameterBindingTarget.alias(new AliasId(id)));
        }
    }

    public static final class FakeModelSource {
        private final FakeHost host;

        FakeModelSource(final FakeHost host) {
            this.host = host;
        }

        public List<?> allArtMeshes() {
            host.artMeshesCalls.incrementAndGet();
            return host.artMeshes;
        }

        public List<?> allArtPaths() {
            host.artPathsCalls.incrementAndGet();
            return host.artPaths;
        }

        public List<?> allDeformers() {
            host.deformersCalls.incrementAndGet();
            return host.deformers;
        }

        public List<?> allGlues() {
            host.gluesCalls.incrementAndGet();
            return host.glues;
        }

        public List<?> parts() {
            host.partsCalls.incrementAndGet();
            return host.parts;
        }

        public List<?> allAliases() {
            host.aliasesCalls.incrementAndGet();
            return host.aliases;
        }

        public FakeParameterSourceSet parameterSourceSet() {
            return new FakeParameterSourceSet(host);
        }
    }

    public static final class FakeParameterSourceSet {
        private final FakeHost host;

        FakeParameterSourceSet(final FakeHost host) {
            this.host = host;
        }

        public FakeParameterSource get(final FakeGuid guid) {
            for (FakeParameter p : host.parameters) {
                if (p.source().guid().value().equals(guid.value())) {
                    return p.source();
                }
            }
            return null;
        }
    }

    public static final class FakeModel {
        private final FakeHost host;
        private final FakeParameterSet parameterSet;

        FakeModel(final FakeHost host) {
            this.host = host;
            this.parameterSet = new FakeParameterSet(host);
        }

        public List<?> allArtMeshes() {
            return host.artMeshInstances;
        }

        public List<?> allDeformers() {
            return host.deformerInstances;
        }

        public FakeParameterSet parameterSet() {
            return parameterSet;
        }
    }

    public static final class FakeParameterSet {
        private final FakeHost host;

        FakeParameterSet(final FakeHost host) {
            this.host = host;
        }

        public List<?> parameters() {
            return host.parameters;
        }
    }

    public static final class FakeParameter {
        private final FakeId id;
        private final FakeParameterSource source;

        FakeParameter(final String id, final String guid) {
            this.id = new FakeId(id);
            this.source = new FakeParameterSource(this.id, guid);
        }

        public FakeId id() {
            return id;
        }

        public FakeParameterSource source() {
            return source;
        }
    }

    public static final class FakeParameterSource {
        private final FakeId id;
        private final FakeGuid guid;

        FakeParameterSource(final FakeId id, final String guid) {
            this.id = id;
            this.guid = new FakeGuid(guid);
        }

        public FakeId id() {
            return id;
        }

        public FakeGuid guid() {
            return guid;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeGuid {
        private final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public abstract static class FakeControllable {
        final FakeHost host;
        final FakeId id;
        final List<FakeBinding> bindings;
        final List<FakeMorphTarget> morphTargets = new ArrayList<>();

        FakeControllable(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            this.host = host;
            this.id = new FakeId(id);
            this.bindings = new ArrayList<>(bindings);
        }

        public FakeId id() {
            return id;
        }

        public FakeKeyformGrid keyformGrid() {
            host.keyformGridCalls.incrementAndGet();
            return new FakeKeyformGrid(bindings);
        }

        public FakeMorphTargetSet morphTargetSet() {
            host.morphTargetSetCalls.incrementAndGet();
            return new FakeMorphTargetSet(morphTargets);
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        FakeArtMesh(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }
    }

    public static final class FakeArtMeshInstance {
        private final FakeArtMesh source;

        FakeArtMeshInstance(final FakeArtMesh source) {
            this.source = source;
        }

        public FakeArtMesh source() {
            return source;
        }
    }

    public static final class FakeArtPath extends FakeControllable {
        FakeArtPath(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }
    }

    public static final class FakeWarpDeformer extends FakeControllable {
        FakeWarpDeformer(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }
    }

    public static final class FakeRotationDeformer extends FakeControllable {
        FakeRotationDeformer(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }
    }

    public static class FakeDeformerInstance {
        private final FakeControllable source;

        FakeDeformerInstance(final FakeControllable source) {
            this.source = source;
        }

        public FakeControllable source() {
            return source;
        }
    }

    public static final class FakeWarpInstance extends FakeDeformerInstance {
        FakeWarpInstance(final FakeWarpDeformer source) {
            super(source);
        }
    }

    public static final class FakeRotationInstance extends FakeDeformerInstance {
        FakeRotationInstance(final FakeRotationDeformer source) {
            super(source);
        }
    }

    public static final class FakeGlue extends FakeControllable {
        FakeGlue(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }
    }

    public static final class FakePart extends FakeControllable {
        FakePart(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }

        public FakeId partId() {
            host.partIdCalls.incrementAndGet();
            return id;
        }

        public List<?> keyforms() {
            return List.of();
        }
    }

    public static final class FakeAlias extends FakeControllable {
        FakeAlias(final FakeHost host, final String id, final List<FakeBinding> bindings) {
            super(host, id, bindings);
        }

        @Override
        public FakeId id() {
            host.aliasIdCalls.incrementAndGet();
            return id;
        }
    }

    public static final class FakeKeyformGrid {
        private final List<FakeBinding> bindings;

        FakeKeyformGrid(final List<FakeBinding> bindings) {
            this.bindings = bindings;
        }

        public List<FakeBinding> bindings() {
            return bindings;
        }
    }

    public static final class FakeBinding {
        private final FakeId parameterId;
        private final List<Float> keys;

        FakeBinding(final String parameterId, final List<Float> keys) {
            this.parameterId = new FakeId(parameterId);
            this.keys = keys;
        }

        public FakeId parameterId() {
            return parameterId;
        }

        public List<Float> keys() {
            return keys;
        }
    }

    public static final class FakeMorphTargetSet {
        private final List<FakeMorphTarget> targets;

        FakeMorphTargetSet(final List<FakeMorphTarget> targets) {
            this.targets = targets;
        }

        public List<FakeMorphTarget> targets() {
            return targets;
        }
    }

    public static final class FakeMorphTarget {
        private final FakeGuid parameterGuid;
        private final float keyValue;
        private final FakeGuid keyformGuid;

        FakeMorphTarget(final String parameterGuid, final float keyValue, final String keyformGuid) {
            this.parameterGuid = new FakeGuid(parameterGuid);
            this.keyValue = keyValue;
            this.keyformGuid = new FakeGuid(keyformGuid);
        }

        public FakeGuid parameterGuid() {
            return parameterGuid;
        }

        public float keyValue() {
            return keyValue;
        }

        public FakeGuid keyformGuid() {
            return keyformGuid;
        }
    }
}
