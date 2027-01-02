package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorGlueAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.ObjectPackageTestBridge;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterBindingAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterBindingVetoedException;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueWeightsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import dev.turboism.sdk.cubism.event.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorGlueWeightsAndParameterBindingTest {

    private static final String M = "cubism.editor-model.";
    private static final String H = "cubism.editor-history.semantic.";

    @Test
    void parameterBindingWritesEmitFourPhaseLifecycleAndHonorBeforeVeto() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ParameterBindingLifecycleEvents lifecycleEvents = new ParameterBindingLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("param.binding.lifecycle.test");
        final java.util.concurrent.atomic.AtomicBoolean shouldVeto =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BeforeVeto:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("blocked-binding");
            }
        });
        broker.subscribe(
                owner.key(),
                ParameterBindingLifecycleEvent.Before.class,
                event -> phases.add("Before:" + event.operation()));
        broker.subscribe(
                owner.key(), ParameterBindingLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
        broker.subscribe(
                owner.key(),
                ParameterBindingLifecycleEvent.After.class,
                event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
        owner.activate();

        EditorHostThread.dispatch("parameter binding lifecycle", () -> {
            final BindingFixture fixture = new BindingFixture(true, lifecycleEvents);
            BindingFixture.CURRENT = fixture;
            try {
                // 1. Vetoed bind -> zero mutation, zero semantic admission.
                final java.util.concurrent.atomic.AtomicBoolean semanticAdmitted =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                assertThrows(ParameterBindingVetoedException.class, () -> {
                    DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admittedOutcome -> {
                                semanticAdmitted.set(true);
                                admittedOutcome.getAsBoolean();
                            },
                            () -> {
                                fixture.access.bind(
                                        fixture.target,
                                        List.of(
                                                new ParameterBindingPoint(new ParameterBindingPointId("p0"), -1.0F),
                                                new ParameterBindingPoint(new ParameterBindingPointId("p1"), 1.0F)));
                                return null;
                            });
                });
                assertFalse(semanticAdmitted.get());
                assertTrue(fixture.glue.grid.bindings.isEmpty());
                assertEquals(List.of("BeforeVeto:BIND"), phases);

                // 2. Admitted bind -> 4-phase lifecycle; idempotent repeat -> zero events.
                phases.clear();
                shouldVeto.set(false);
                fixture.access.bind(
                        fixture.target,
                        List.of(
                                new ParameterBindingPoint(new ParameterBindingPointId("p0"), -1.0F),
                                new ParameterBindingPoint(new ParameterBindingPointId("p1"), 1.0F)));
                assertEquals(List.of("BeforeVeto:BIND", "Before:BIND", "On:BIND", "After:BIND:true"), phases);
                phases.clear();
                assertThrows(
                        IllegalStateException.class,
                        () -> fixture.access.bind(
                                fixture.target,
                                List.of(
                                        new ParameterBindingPoint(new ParameterBindingPointId("p0"), -1.0F),
                                        new ParameterBindingPoint(new ParameterBindingPointId("p1"), 1.0F))));
                assertTrue(phases.isEmpty(), "rejected duplicate bind must emit zero lifecycle events");

                // 3. Unbind so bindValues can be exercised cleanly (vetoed & admitted).
                fixture.access.unbind(fixture.target);
                phases.clear();
                shouldVeto.set(true);
                assertThrows(
                        ParameterBindingVetoedException.class,
                        () -> fixture.access.bindValues(fixture.target, List.of(-1.0F, 0.0F, 1.0F)));
                assertEquals(List.of("BeforeVeto:BIND_VALUES"), phases);

                phases.clear();
                shouldVeto.set(false);
                fixture.access.bindValues(fixture.target, List.of(-1.0F, 0.0F, 1.0F));
                assertEquals(
                        List.of(
                                "BeforeVeto:BIND_VALUES",
                                "Before:BIND_VALUES",
                                "On:BIND_VALUES",
                                "After:BIND_VALUES:true"),
                        phases);

                // 4. Vetoed & admitted createPoint.
                phases.clear();
                shouldVeto.set(true);
                assertThrows(
                        ParameterBindingVetoedException.class,
                        () -> fixture.access.createPoint(
                                fixture.target, new ParameterBindingPoint(new ParameterBindingPointId("p-new"), 0.5F)));
                assertEquals(List.of("BeforeVeto:CREATE_POINT"), phases);

                phases.clear();
                shouldVeto.set(false);
                fixture.access.createPoint(
                        fixture.target, new ParameterBindingPoint(new ParameterBindingPointId("p-new"), 0.5F));
                assertEquals(
                        List.of(
                                "BeforeVeto:CREATE_POINT",
                                "Before:CREATE_POINT",
                                "On:CREATE_POINT",
                                "After:CREATE_POINT:true"),
                        phases);

                // 5. Vetoed & admitted movePoint.
                phases.clear();
                shouldVeto.set(true);
                assertThrows(
                        ParameterBindingVetoedException.class,
                        () -> fixture.access.movePoint(fixture.target, fixture.pointIdForValue(0.5F), 0.25F));
                assertEquals(List.of("BeforeVeto:MOVE_POINT"), phases);

                phases.clear();
                shouldVeto.set(false);
                fixture.access.movePoint(fixture.target, fixture.pointIdForValue(0.5F), 0.25F);
                assertEquals(
                        List.of("BeforeVeto:MOVE_POINT", "Before:MOVE_POINT", "On:MOVE_POINT", "After:MOVE_POINT:true"),
                        phases);

                // 6. Vetoed & admitted deletePoint.
                phases.clear();
                shouldVeto.set(true);
                assertThrows(
                        ParameterBindingVetoedException.class,
                        () -> fixture.access.deletePoint(fixture.target, fixture.pointIdForValue(0.25F)));
                assertEquals(List.of("BeforeVeto:DELETE_POINT"), phases);

                phases.clear();
                shouldVeto.set(false);
                fixture.access.deletePoint(fixture.target, fixture.pointIdForValue(0.25F));
                assertEquals(
                        List.of(
                                "BeforeVeto:DELETE_POINT",
                                "Before:DELETE_POINT",
                                "On:DELETE_POINT",
                                "After:DELETE_POINT:true"),
                        phases);

                // 7. Vetoed & admitted unbind + idempotent repeat.
                phases.clear();
                shouldVeto.set(true);
                assertThrows(ParameterBindingVetoedException.class, () -> fixture.access.unbind(fixture.target));
                assertEquals(List.of("BeforeVeto:UNBIND"), phases);

                phases.clear();
                shouldVeto.set(false);
                fixture.access.unbind(fixture.target);
                assertEquals(List.of("BeforeVeto:UNBIND", "Before:UNBIND", "On:UNBIND", "After:UNBIND:true"), phases);
                phases.clear();
                fixture.access.unbind(fixture.target);
                assertTrue(phases.isEmpty(), "idempotent unbind must emit zero lifecycle events");
            } finally {
                BindingFixture.CURRENT = null;
            }
            return null;
        });
    }

    @Test
    void glueVertexBindingsCodecReadsWritesValidatesAndClears() {
        final FakeArtMesh meshA = new FakeArtMesh("art-a", List.of(100L, 101L, 102L));
        final FakeArtMesh meshB = new FakeArtMesh("art-b", List.of(200L, 201L, 202L, 203L));
        final FakeGlueSource glue = new FakeGlueSource("GlueSeam", "glue-guid-1", meshA, meshB);
        final VerifiedMemberResolver resolver = glueWeightsResolver("5.3.04", null, null);

        final ObjectPackageTestBridge.GlueCodec codec = ObjectPackageTestBridge.glueCodec(resolver);
        assertEquals(List.of(), codec.read(glue));

        final List<GlueVertexBinding> requested =
                List.of(new GlueVertexBinding(0, 2, 0.25F, 0.75F), new GlueVertexBinding(2, 1, 0.8F, 0.2F));
        final ObjectPackageTestBridge.EncodedGlue encoded = codec.encode(meshA, meshB, requested);
        assertArrayEquals(new long[] {100L, 202L, 102L, 201L}, encoded.bindVertexUids());
        assertArrayEquals(new float[] {0.25F, 0.75F, 0.8F, 0.2F}, encoded.weights());

        codec.writeRaw(glue, encoded);
        assertEquals(1, glue.updatedCalls);
        assertTrue(codec.matchesRaw(glue, encoded));
        assertEquals(requested, codec.read(glue));

        // Clearing bindings sets empty arrays and marks updated.
        codec.writeRaw(glue, codec.encode(meshA, meshB, List.of()));
        assertEquals(2, glue.updatedCalls);
        assertEquals(List.of(), codec.read(glue));
        assertArrayEquals(new long[0], glue.bindVertexUids);
        assertArrayEquals(new float[0], glue.weights);

        // Out-of-bounds vertex index on A or B fails before mutation.
        assertThrows(
                IllegalArgumentException.class,
                () -> codec.encode(meshA, meshB, List.of(new GlueVertexBinding(3, 0, 0.5F, 0.5F))));
        assertThrows(
                IllegalArgumentException.class,
                () -> codec.encode(meshA, meshB, List.of(new GlueVertexBinding(0, 4, 0.5F, 0.5F))));

        // Duplicate (vertexIndexA, vertexIndexB) pair fails before mutation.
        assertThrows(
                IllegalArgumentException.class,
                () -> codec.encode(
                        meshA,
                        meshB,
                        List.of(new GlueVertexBinding(1, 2, 0.4F, 0.6F), new GlueVertexBinding(1, 2, 0.5F, 0.5F))));

        // Invalid weights fail in GlueVertexBinding record constructor.
        assertThrows(IllegalArgumentException.class, () -> new GlueVertexBinding(-1, 0, 0.5F, 0.5F));
        assertThrows(IllegalArgumentException.class, () -> new GlueVertexBinding(0, -1, 0.5F, 0.5F));
        assertThrows(IllegalArgumentException.class, () -> new GlueVertexBinding(0, 0, Float.NaN, 0.5F));
        assertThrows(IllegalArgumentException.class, () -> new GlueVertexBinding(0, 0, -0.1F, 0.5F));
        assertThrows(IllegalArgumentException.class, () -> new GlueVertexBinding(0, 0, 0.5F, 1.1F));
    }

    @Test
    void glueVertexBindingsFailClosedWithoutVerifiedCapabilityOrSelector() {
        final FakeArtMesh meshA = new FakeArtMesh("art-a", List.of(10L));
        final FakeArtMesh meshB = new FakeArtMesh("art-b", List.of(20L));
        final FakeGlueSource glue = new FakeGlueSource("GlueSeam", "glue-guid-1", meshA, meshB);

        final VerifiedMemberResolver missingCapability =
                glueWeightsResolver("5.3.04", EditorGlueWeightsSelectorContract.CAPABILITY_ID, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> ObjectPackageTestBridge.glueCodec(missingCapability).read(glue));
        assertThrows(
                UnsupportedOperationException.class,
                () -> ObjectPackageTestBridge.glueCodec(missingCapability).requireWriteAuthorized());

        final VerifiedMemberResolver missingWriteAlias =
                glueWeightsResolver("5.3.04", null, "cubism.editor-model.glue-source.set-weights");
        assertThrows(
                UnsupportedOperationException.class,
                () -> ObjectPackageTestBridge.glueCodec(missingWriteAlias).requireWriteAuthorized());
    }

    @Test
    void storedGlueAuthoringSnapshotReadsGridFormsAndFailsClosedWithoutContract() {
        final FakeArtMesh meshA = new FakeArtMesh("art-a", List.of(100L, 101L));
        final FakeArtMesh meshB = new FakeArtMesh("art-b", List.of(200L, 201L));
        final FakeGlueSource glue = new FakeGlueSource("GlueSeam", "glue-guid-1", meshA, meshB);
        glue.bindVertexUids = new long[] {100L, 201L};
        glue.weights = new float[] {0.4F, 0.6F};
        glue.grid.bind(new FakeParameter("ParamAngleX", "param-guid-1", -30F, 0F, 30F), List.of(-30F, 0F, 30F));

        final VerifiedMemberResolver resolver = glueAuthoringReadResolver("5.3.04", null, null);
        final GlueAuthoringSnapshot snapshot = EditorHostThread.dispatch(
                "read glue snapshot",
                () -> new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("GlueSeam"), glue));

        assertEquals(new GlueId("GlueSeam"), snapshot.glueId());
        assertEquals("glue-guid-1", snapshot.sourceGuid());
        assertEquals("art-a", snapshot.drawableAGuid());
        assertEquals("art-b", snapshot.drawableBGuid());
        assertEquals(List.of(100L, 201L), snapshot.bindVertexUids());
        assertEquals(List.of(0.4F, 0.6F), snapshot.weights());
        assertEquals(1, snapshot.axes().size());
        assertEquals(new ParameterId("ParamAngleX"), snapshot.axes().get(0).parameterId());
        assertEquals(List.of(-30F, 0F, 30F), snapshot.axes().get(0).keys());
        assertEquals(3, snapshot.forms().size());
        assertEquals(3, snapshot.cells().size());

        // Off-EDT access is rejected.
        assertThrows(
                IllegalStateException.class,
                () -> new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("GlueSeam"), glue));

        // Missing capability or alias fails closed.
        for (String capability : EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS) {
            final VerifiedMemberResolver missing = glueAuthoringReadResolver("5.3.04", capability, null);
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> EditorHostThread.dispatch(
                            "missing cap",
                            () -> new EditorGlueAuthoringReadAccess(missing).read(new GlueId("GlueSeam"), glue)));
        }
        for (String alias : EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES) {
            final VerifiedMemberResolver missing = glueAuthoringReadResolver("5.3.04", null, alias);
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> EditorHostThread.dispatch(
                            "missing alias",
                            () -> new EditorGlueAuthoringReadAccess(missing).read(new GlueId("GlueSeam"), glue)));
        }
    }

    @Test
    void glueParameterBindingWriteTransactionCommitRollbackAndUndoRedo() {
        EditorHostThread.dispatch("Glue parameter binding lifecycle", () -> {
            for (boolean abort : List.of(false, true)) {
                final BindingFixture f = new BindingFixture(true);
                final GlueAuthoringSnapshot before = f.readSnapshot();
                assertTrue(f.glue.grid.bindings.isEmpty());

                final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Bind Glue"), () -> {
                    f.access.bindValues(f.target, List.of(1F, -1F, 0F));
                    if (abort) throw new IllegalStateException("abort after glue bind");
                    return null;
                });

                assertEquals(
                        abort ? AuthoringTransactionOutcome.ROLLED_BACK : AuthoringTransactionOutcome.COMMITTED,
                        result.outcome());

                if (abort) {
                    assertEquals(before, f.readSnapshot());
                    assertTrue(f.history.isEmpty());
                    assertTrue(f.glue.grid.bindings.isEmpty());
                } else {
                    assertEquals(List.of(-1F, 0F, 1F), f.glue.grid.bindings.get(0).keys);
                    final GlueAuthoringSnapshot afterBind = f.readSnapshot();
                    f.lastEdit.undo();
                    assertEquals(before, f.readSnapshot());
                    f.lastEdit.redo();
                    assertEquals(afterBind, f.readSnapshot());

                    // createPoint, movePoint, deletePoint, unbind
                    f.access.createPoint(
                            f.target, new ParameterBindingPoint(new ParameterBindingPointId("p-half"), 0.5F));
                    assertEquals(List.of(-1F, 0F, 0.5F, 1F), f.glue.grid.bindings.get(0).keys);

                    f.access.movePoint(f.target, f.pointIdForValue(0.5F), 0.25F);
                    assertEquals(List.of(-1F, 0F, 0.25F, 1F), f.glue.grid.bindings.get(0).keys);

                    f.access.deletePoint(f.target, f.pointIdForValue(0.25F));
                    assertEquals(List.of(-1F, 0F, 1F), f.glue.grid.bindings.get(0).keys);

                    f.access.unbind(f.target);
                    assertTrue(f.glue.grid.bindings.isEmpty());
                    assertFalse(f.history.isEmpty());
                }
            }
            return null;
        });
    }

    @Test
    void glueParameterBindingWriteFailsClosedWithoutGlueCapability() {
        EditorHostThread.dispatch("Glue binding capability check", () -> {
            final BindingFixture f = new BindingFixture(false);
            assertThrows(
                    UnsupportedOperationException.class, () -> f.access.bindValues(f.target, List.of(-1F, 0F, 1F)));
            assertTrue(f.glue.grid.bindings.isEmpty());
            return null;
        });
    }

    // ---- Test Doubles & Resolvers ------------------------------------------

    private static VerifiedMemberResolver glueWeightsResolver(
            final String version, final String missingCapability, final String missingAlias) {
        final Set<String> capabilities = new HashSet<>(
                Set.of(EditorGlueWeightsSelectorContract.CAPABILITY_ID, "cubism.editor-model.glue-inspector.write"));
        capabilities.remove(missingCapability);
        final Map<String, StaticSelector> byAlias = new LinkedHashMap<>();
        for (String alias : EditorGlueWeightsSelectorContract.REQUIRED_ALIASES) {
            byAlias.put(alias, method(alias, BindingFixture.class, "unexpected"));
        }
        final List<StaticSelector> wired = List.of(
                classSel(M + "glue-source.class", FakeGlueSource.class),
                method(M + "glue-source.target-art-mesh-a", FakeGlueSource.class, "targetA"),
                method(M + "glue-source.target-art-mesh-b", FakeGlueSource.class, "targetB"),
                method(M + "glue-source.bind-vertex-uids", FakeGlueSource.class, "getBindVertexUids"),
                method(M + "glue-source.set-bind-vertex-uids", FakeGlueSource.class, "setBindVertexUids", long[].class),
                method(M + "glue-source.weights", FakeGlueSource.class, "getWeights"),
                method(M + "glue-source.set-weights", FakeGlueSource.class, "setWeights", float[].class),
                method(M + "glue-source.cached-bind-vertex-indices", FakeGlueSource.class, "cachedIndices"),
                method(M + "glue-source.set-updated", FakeGlueSource.class, "setUpdated"),
                method(M + "parameter-controllable-source.extensions", FakeArtMesh.class, "extensions"),
                classSel(M + "editable-mesh-extension.class", FakeEditableMeshExt.class),
                method(M + "editable-mesh-extension.mesh", FakeEditableMeshExt.class, "mesh"),
                method(M + "editable-mesh.points", FakeEditableMesh.class, "points"),
                method(M + "editable-mesh-point.uid", FakeMeshPoint.class, "uid"));
        wired.forEach(s -> byAlias.put(s.alias(), s));
        final List<StaticSelector> selectors = byAlias.values().stream()
                .filter(s -> !s.alias().equals(missingAlias))
                .toList();
        return TestVerifiedResolvers.create(
                version,
                EditorGlueWeightsSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors,
                FakeGlueSource.class.getClassLoader());
    }

    private static VerifiedMemberResolver glueAuthoringReadResolver(
            final String version, final String missingCapability, final String missingAlias) {
        final Set<String> capabilities = new HashSet<>(EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS);
        capabilities.remove(missingCapability);
        final List<StaticSelector> selectors = glueAuthoringSelectors().stream()
                .filter(s -> !s.alias().equals(missingAlias))
                .toList();
        return TestVerifiedResolvers.create(
                version,
                EditorGlueAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors,
                FakeGlueSource.class.getClassLoader());
    }

    private static List<StaticSelector> glueAuthoringSelectors() {
        return List.of(
                method(M + "guid.value", FakeGuid.class, "value"),
                method(M + "form-guid.value", FakeGuid.class, "value"),
                method(M + "id.value", FakeId.class, "value"),
                method(M + "parameter-controllable-source.guid", FakeGlueSource.class, "guid"),
                method(M + "art-mesh-source.guid", FakeArtMesh.class, "guid"),
                method(M + "glue-source.target-art-mesh-a", FakeGlueSource.class, "targetA"),
                method(M + "glue-source.target-art-mesh-b", FakeGlueSource.class, "targetB"),
                method(M + "glue-source.bind-vertex-uids", FakeGlueSource.class, "getBindVertexUids"),
                method(M + "glue-source.weights", FakeGlueSource.class, "getWeights"),
                method(M + "glue-source.keyforms", FakeGlueSource.class, "keyforms"),
                method(M + "glue-form.intensity", FakeGlueForm.class, "intensity"),
                method(M + "parameter-controllable.keyform-grid", FakeGlueSource.class, "grid"),
                method(M + "keyform-grid.bindings", FakeKeyformGrid.class, "bindings"),
                method(M + "keyform-binding.keys", FakeKeyformBinding.class, "keys"),
                method(M + "keyform-binding.parameter-guid", FakeKeyformBinding.class, "parameterGuid"),
                method(M + "keyform-binding.parameter-id", FakeKeyformBinding.class, "parameterId"),
                method(M + "parameter-source.minimum", FakeParameter.class, "minimum"),
                method(M + "parameter-source.default", FakeParameter.class, "defaultValue"),
                method(M + "parameter-source.maximum", FakeParameter.class, "maximum"),
                method(H + "keyform-binding.parameter", FakeKeyformBinding.class, "parameter"),
                method(H + "form.guid", FakeGlueForm.class, "guid"),
                method(H + "keyform-grid.forms-for-guid", FakeKeyformGrid.class, "rowsForGuid", FakeGuid.class),
                method(H + "keyform-on-grid.access-key", FakeGridRow.class, "accessKey"),
                method(H + "keyform-access-key.coordinates", FakeAccessKey.class, "coordinates"),
                method(H + "key-on-parameter.binding", FakeCoordinate.class, "binding"),
                method(H + "key-on-parameter.value", FakeCoordinate.class, "value"));
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        return StaticSelector.method(
                alias,
                owner.getName().replace('.', '/'),
                name,
                descriptor(owner, name, params),
                StaticSelector.ACCESS_PUBLIC);
    }

    private static StaticSelector classSel(final String alias, final Class<?> owner) {
        return StaticSelector.classSelector(alias, owner.getName().replace('.', '/'));
    }

    private static String descriptor(final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final var m = owner.getDeclaredMethod(name, params);
            final StringBuilder sb = new StringBuilder("(");
            for (Class<?> p : m.getParameterTypes()) sb.append(p.descriptorString());
            sb.append(")").append(m.getReturnType().descriptorString());
            return sb.toString();
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    public static final class BindingFixture {
        static BindingFixture CURRENT;

        final FakeArtMesh meshA = new FakeArtMesh("art-a", List.of(100L, 101L));
        final FakeArtMesh meshB = new FakeArtMesh("art-b", List.of(200L, 201L));
        final FakeGlueSource glue = new FakeGlueSource("GlueSeam", "glue-guid-1", meshA, meshB);
        final FakeParameter parameter = new FakeParameter("ParamAngleX", "param-guid-1", -1F, 0F, 1F);
        final List<HistoryEntry> history = new ArrayList<>();
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "glue-binding-test", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
        final ParameterBindingTarget target = ParameterBindingTarget.glue(new GlueId("GlueSeam"));
        FakeEdit lastEdit;
        long revision;
        final EditorAuthoringTransactionCoordinator coordinator;
        final VerifiedMemberResolver resolver;
        final EditorParameterBindingAccess access;

        BindingFixture(final boolean authorizeGlueWrite) {
            this(authorizeGlueWrite, new ParameterBindingLifecycleEvents());
        }

        BindingFixture(final boolean authorizeGlueWrite, final ParameterBindingLifecycleEvents lifecycleEvents) {
            CURRENT = this;
            final Set<String> caps = new HashSet<>();
            caps.addAll(EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS);
            caps.add(EditorParameterBindingReadSelectorContract.CAPABILITY_ID);
            caps.add(EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID);
            if (authorizeGlueWrite) {
                caps.add(EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID);
            }
            final Map<String, StaticSelector> aliases = new LinkedHashMap<>();
            for (StaticSelector s : glueAuthoringSelectors()) aliases.put(s.alias(), s);
            for (String alias : EditorParameterBindingWriteSelectorContract.REQUIRED_ALIASES) {
                aliases.putIfAbsent(alias, method(alias, BindingFixture.class, "unexpected"));
            }
            final List<StaticSelector> wired = List.of(
                    StaticSelector.staticMethod(
                            M + "app-controller.instance",
                            BindingFixture.class.getName().replace('.', '/'),
                            "instance",
                            "()L" + BindingFixture.class.getName().replace('.', '/') + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    method(M + "app-controller.complete-pack", BindingFixture.class, "pack"),
                    method(M + "complete-pack.update-parameter", BindingFixture.class, "refresh", boolean.class),
                    method(M + "complete-pack.update-part-palette", BindingFixture.class, "refresh", boolean.class),
                    method(M + "complete-pack.update-deformer-palette", BindingFixture.class, "refresh", boolean.class),
                    method(M + "complete-pack.repaint-canvas", BindingFixture.class, "refresh", boolean.class),
                    method(M + "model-source.update-instances", BindingFixture.class, "update"),
                    method(M + "parameter-source.guid", FakeParameter.class, "guid"),
                    method(M + "parameter-controllable-source.handler", FakeGlueSource.class, "handler"),
                    method(
                            M + "parameter-controllable-handler.create-undo-for-all-edit",
                            FakeGlueSource.class,
                            "snapshot",
                            String.class),
                    method(M + "keyform-grid.add-key", FakeKeyformGrid.class, "addKey", float.class, FakeGuid.class),
                    method(
                            M + "keyform-grid.remove-key",
                            FakeKeyformGrid.class,
                            "removeKey",
                            float.class,
                            FakeGuid.class),
                    method(
                            M + "keyform-grid.rearrange-keys",
                            FakeKeyformGrid.class,
                            "rearrangeKeys",
                            FakeGuid.class,
                            List.class,
                            List.class),
                    method(
                            M + "keyform-grid.remove-all-key",
                            FakeKeyformGrid.class,
                            "removeAllKey",
                            Object.class,
                            FakeGuid.class),
                    method(M + "model.parameter-set", BindingFixture.class, "pack"),
                    method(M + "undo.add", FakeEdit.class, "add", FakeUndo.class, boolean.class),
                    method(M + "undo.add-listener", FakeUndo.class, "listen", FakeListener.class),
                    method(M + "undo.execute-undo", FakeUndo.class, "undo"),
                    method(M + "undo.group-undo", FakeUndo.class, "undo"),
                    classSel(M + "undo-listener.class", FakeListener.class));
            wired.forEach(s -> aliases.put(s.alias(), s));
            this.resolver = TestVerifiedResolvers.create(
                    "5.3.04",
                    EditorParameterBindingWriteSelectorContract.ADAPTER_SLICE_ID,
                    caps,
                    List.copyOf(aliases.values()),
                    BindingFixture.class.getClassLoader());
            this.coordinator =
                    new EditorAuthoringTransactionCoordinator(new EditorAuthoringTransactionCoordinator.Host() {
                        @Override
                        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding b) {
                            return b.equals(binding);
                        }

                        @Override
                        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding b) {
                            return new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    1L,
                                    history.size(),
                                    history.size(),
                                    List.copyOf(history),
                                    !history.isEmpty(),
                                    false,
                                    "doc-1",
                                    "mgr-1");
                        }

                        @Override
                        public Object beginEdit(
                                final EditorAuthoringTransactionCoordinator.Binding b, final String label) {
                            lastEdit = new FakeEdit(BindingFixture.this);
                            return lastEdit;
                        }

                        @Override
                        public void endEdit(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final Object edit,
                                final boolean abort) {
                            final FakeEdit e = (FakeEdit) edit;
                            if (abort) {
                                e.undo();
                            } else {
                                if (!e.undos.isEmpty()) {
                                    e.undos.get(e.undos.size() - 1).after = captureState(glue.grid);
                                }
                                revision++;
                                history.add(new HistoryEntry(history.size(), "glue-bind", true));
                            }
                        }

                        @Override
                        public void undoEditGroup(
                                final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {
                            ((FakeEdit) edit).undo();
                        }

                        @Override
                        public void refresh(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final Set<EditorRefreshRequirement> requirements) {}

                        @Override
                        public Optional<String> committedHistoryEntryId(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final HistorySnapshot before,
                                final HistorySnapshot after,
                                final String id,
                                final String label) {
                            return Optional.of("glue-bind");
                        }

                        @Override
                        public String diagnosticId(final String code, final Throwable failure) {
                            return code;
                        }
                    });
            this.access = new EditorParameterBindingAccess(
                    resolver,
                    "model",
                    this,
                    this,
                    new ParameterId("ParamAngleX"),
                    (id, model) -> {},
                    (id, src, model, paramId, requested) -> glue.grid.bindings.isEmpty()
                            ? List.of()
                            : List.of(new ParameterBinding(
                                    target,
                                    paramId,
                                    ParameterBindingFamily.KEYFORM_GRID,
                                    glue.grid.bindings.get(0).keys.stream()
                                            .map(v ->
                                                    new ParameterBindingPoint(new ParameterBindingPointId("p" + v), v))
                                            .toList())),
                    (id, src, model, t) -> t.type() == ParameterBindingTargetType.GLUE ? glue : null,
                    (model, paramId) -> parameter,
                    coordinator,
                    () -> binding,
                    new CoordinatorAuthoringWriter(coordinator, resolver, () -> binding),
                    null,
                    lifecycleEvents,
                    null);
        }

        public static BindingFixture instance() {
            return CURRENT;
        }

        public BindingFixture pack() {
            return this;
        }

        public void refresh(final boolean immediate) {}

        public void update() {}

        public void unexpected() {
            throw new AssertionError("unexpected selector invocation");
        }

        GlueAuthoringSnapshot readSnapshot() {
            return new EditorGlueAuthoringReadAccess(resolver).read(new GlueId("GlueSeam"), glue);
        }

        ParameterBindingPointId pointIdForValue(final float value) {
            return new ParameterBindingPointId("p" + value);
        }

        static Map<FakeParameter, List<Float>> captureState(final FakeKeyformGrid grid) {
            final Map<FakeParameter, List<Float>> copy = new HashMap<>();
            for (FakeKeyformBinding b : grid.bindings) {
                copy.put(b.parameter, List.copyOf(b.keys));
            }
            return copy;
        }
    }

    public interface FakeListener {
        void changed(FakeUndo undo);
    }

    public static class FakeUndo {
        final FakeKeyformGrid grid;
        final Map<FakeParameter, List<Float>> before;
        Map<FakeParameter, List<Float>> after;
        final List<FakeListener> listeners = new ArrayList<>();

        FakeUndo(final FakeKeyformGrid grid) {
            this.grid = grid;
            this.before = BindingFixture.captureState(grid);
        }

        public boolean listen(final FakeListener listener) {
            listeners.add(listener);
            return true;
        }

        public void undo() {
            restore(before);
            listeners.forEach(l -> l.changed(this));
        }

        public void redo() {
            if (after != null) restore(after);
            listeners.forEach(l -> l.changed(this));
        }

        private void restore(final Map<FakeParameter, List<Float>> state) {
            grid.bindings.clear();
            for (var entry : state.entrySet()) {
                grid.bindings.add(new FakeKeyformBinding(entry.getKey(), entry.getValue()));
            }
            grid.rebuildForms();
        }
    }

    public static final class FakeEdit extends FakeUndo {
        final List<FakeUndo> undos = new ArrayList<>();

        FakeEdit(final BindingFixture fixture) {
            super(fixture.glue.grid);
        }

        public boolean add(final FakeUndo undo, final boolean significant) {
            if (!undos.isEmpty()) {
                undos.get(undos.size() - 1).after = BindingFixture.captureState(grid);
            }
            undos.add(undo);
            return true;
        }

        @Override
        public void undo() {
            for (int i = undos.size() - 1; i >= 0; i--) undos.get(i).undo();
            listeners.forEach(l -> l.changed(this));
        }

        @Override
        public void redo() {
            for (FakeUndo u : undos) u.redo();
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeMeshPoint {
        final long uid;

        FakeMeshPoint(final long uid) {
            this.uid = uid;
        }

        public long uid() {
            return uid;
        }
    }

    public static final class FakeEditableMesh {
        final List<FakeMeshPoint> points;

        FakeEditableMesh(final List<Long> uids) {
            this.points = uids.stream().map(FakeMeshPoint::new).toList();
        }

        public List<FakeMeshPoint> points() {
            return points;
        }
    }

    public static final class FakeEditableMeshExt {
        final FakeEditableMesh mesh;

        FakeEditableMeshExt(final List<Long> uids) {
            this.mesh = new FakeEditableMesh(uids);
        }

        public FakeEditableMesh mesh() {
            return mesh;
        }
    }

    public static final class FakeArtMesh {
        final FakeGuid guid;
        final List<Object> extensions;

        FakeArtMesh(final String guid, final List<Long> pointUids) {
            this.guid = new FakeGuid(guid);
            this.extensions = List.of(new FakeEditableMeshExt(pointUids));
        }

        public FakeGuid guid() {
            return guid;
        }

        public List<Object> extensions() {
            return extensions;
        }
    }

    public static final class FakeGlueForm {
        final FakeGuid guid;
        final float intensity;

        FakeGlueForm(final String guid, final float intensity) {
            this.guid = new FakeGuid(guid);
            this.intensity = intensity;
        }

        public FakeGuid guid() {
            return guid;
        }

        public float intensity() {
            return intensity;
        }
    }

    public static final class FakeCoordinate {
        final FakeKeyformBinding binding;
        final float value;

        FakeCoordinate(final FakeKeyformBinding binding, final float value) {
            this.binding = binding;
            this.value = value;
        }

        public FakeKeyformBinding binding() {
            return binding;
        }

        public float value() {
            return value;
        }
    }

    public static final class FakeAccessKey {
        final List<FakeCoordinate> coordinates;

        FakeAccessKey(final List<FakeCoordinate> coordinates) {
            this.coordinates = coordinates;
        }

        public List<FakeCoordinate> coordinates() {
            return coordinates;
        }
    }

    public static final class FakeGridRow {
        final FakeAccessKey accessKey;

        FakeGridRow(final FakeAccessKey accessKey) {
            this.accessKey = accessKey;
        }

        public FakeAccessKey accessKey() {
            return accessKey;
        }
    }

    public static final class FakeKeyformBinding {
        final FakeParameter parameter;
        final List<Float> keys;

        FakeKeyformBinding(final FakeParameter parameter, final List<Float> keys) {
            this.parameter = parameter;
            this.keys = new ArrayList<>(keys);
        }

        public FakeParameter parameter() {
            return parameter;
        }

        public FakeGuid parameterGuid() {
            return parameter.guid;
        }

        public FakeId parameterId() {
            return parameter.id;
        }

        public List<Float> keys() {
            return List.copyOf(keys);
        }
    }

    public static final class FakeKeyformGrid {
        final FakeGlueSource owner;
        final List<FakeKeyformBinding> bindings = new ArrayList<>();
        final Map<String, List<FakeGridRow>> rowsByFormGuid = new LinkedHashMap<>();

        FakeKeyformGrid(final FakeGlueSource owner) {
            this.owner = owner;
        }

        void bind(final FakeParameter param, final List<Float> values) {
            final List<Float> sorted = values.stream().sorted().toList();
            bindings.add(new FakeKeyformBinding(param, sorted));
            rebuildForms();
        }

        void rebuildForms() {
            owner.forms.clear();
            rowsByFormGuid.clear();
            if (bindings.isEmpty()) {
                final FakeGlueForm def = new FakeGlueForm("f-default", 1.0F);
                owner.forms.add(def);
                rowsByFormGuid.put(def.guid.value, List.of(new FakeGridRow(new FakeAccessKey(List.of()))));
                return;
            }
            final FakeKeyformBinding b = bindings.get(0);
            int idx = 0;
            for (float v : b.keys) {
                final String guid = "f-" + (idx++);
                final FakeGlueForm form = new FakeGlueForm(guid, 1.0F);
                owner.forms.add(form);
                rowsByFormGuid.put(
                        guid, List.of(new FakeGridRow(new FakeAccessKey(List.of(new FakeCoordinate(b, v))))));
            }
        }

        public List<FakeKeyformBinding> bindings() {
            return List.copyOf(bindings);
        }

        public List<FakeGridRow> rowsForGuid(final FakeGuid guid) {
            return rowsByFormGuid.getOrDefault(guid.value, List.of());
        }

        public void addKey(final float value, final FakeGuid paramGuid) {
            FakeKeyformBinding b = bindings.stream()
                    .filter(x -> x.parameter.guid.value.equals(paramGuid.value))
                    .findFirst()
                    .orElse(null);
            if (b == null) {
                b = new FakeKeyformBinding(BindingFixture.CURRENT.parameter, List.of());
                bindings.add(b);
            }
            b.keys.add(value);
            b.keys.sort(Float::compare);
            rebuildForms();
        }

        public void removeKey(final float value, final FakeGuid paramGuid) {
            final FakeKeyformBinding b = bindings.stream()
                    .filter(x -> x.parameter.guid.value.equals(paramGuid.value))
                    .findFirst()
                    .orElseThrow();
            b.keys.removeIf(x -> Float.compare(x, value) == 0);
            if (b.keys.isEmpty()) bindings.remove(b);
            rebuildForms();
        }

        public void rearrangeKeys(final FakeGuid paramGuid, final List<Float> from, final List<Float> to) {
            final FakeKeyformBinding b = bindings.stream()
                    .filter(x -> x.parameter.guid.value.equals(paramGuid.value))
                    .findFirst()
                    .orElseThrow();
            b.keys.clear();
            b.keys.addAll(to);
            b.keys.sort(Float::compare);
            rebuildForms();
        }

        public void removeAllKey(final Object paramSet, final FakeGuid paramGuid) {
            bindings.removeIf(x -> x.parameter.guid.value.equals(paramGuid.value));
            rebuildForms();
        }
    }

    public static final class FakeGlueSource {
        final FakeId id;
        final FakeGuid guid;
        final FakeArtMesh targetA;
        final FakeArtMesh targetB;
        long[] bindVertexUids = new long[0];
        float[] weights = new float[0];
        int updatedCalls;
        final List<FakeGlueForm> forms = new ArrayList<>();
        final FakeKeyformGrid grid;

        FakeGlueSource(final String id, final String guid, final FakeArtMesh targetA, final FakeArtMesh targetB) {
            this.id = new FakeId(id);
            this.guid = new FakeGuid(guid);
            this.targetA = targetA;
            this.targetB = targetB;
            this.grid = new FakeKeyformGrid(this);
            this.grid.rebuildForms();
        }

        public FakeId id() {
            return id;
        }

        public FakeGuid guid() {
            return guid;
        }

        public FakeArtMesh targetA() {
            return targetA;
        }

        public FakeArtMesh targetB() {
            return targetB;
        }

        public long[] getBindVertexUids() {
            return bindVertexUids;
        }

        public void setBindVertexUids(final long[] uids) {
            this.bindVertexUids = uids;
        }

        public float[] getWeights() {
            return weights;
        }

        public void setWeights(final float[] weights) {
            this.weights = weights;
        }

        public int[] cachedIndices() {
            return null;
        }

        public void setUpdated() {
            this.updatedCalls++;
        }

        public List<FakeGlueForm> keyforms() {
            return List.copyOf(forms);
        }

        public FakeKeyformGrid grid() {
            return grid;
        }

        public FakeGlueSource handler() {
            return this;
        }

        public FakeUndo snapshot(final String label) {
            return new FakeUndo(grid);
        }
    }

    public static final class FakeParameter {
        final FakeId id;
        final FakeGuid guid;
        final float minimum;
        final float defaultValue;
        final float maximum;

        FakeParameter(final String id, final String guid, final float min, final float def, final float max) {
            this.id = new FakeId(id);
            this.guid = new FakeGuid(guid);
            this.minimum = min;
            this.defaultValue = def;
            this.maximum = max;
        }

        public FakeId id() {
            return id;
        }

        public FakeGuid guid() {
            return guid;
        }

        public float minimum() {
            return minimum;
        }

        public float defaultValue() {
            return defaultValue;
        }

        public float maximum() {
            return maximum;
        }
    }
}
