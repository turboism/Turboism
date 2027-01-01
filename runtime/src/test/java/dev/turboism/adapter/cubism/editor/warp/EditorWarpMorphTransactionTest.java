package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.parameter.BlendShapeBridgeTestFactory;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EditorWarpMorphTransactionTest {
    @Test
    void blendBridgeBindsAndWritesStoredControlsWithUndoAndRedo() throws Exception {
        edt(f -> {
            var parameter = f.model.parameters.stream()
                    .filter(p -> p.id.equals("m"))
                    .findFirst()
                    .orElseThrow();
            var bridge = BlendShapeBridgeTestFactory.create(
                    f.resolver,
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget.warpDeformer(
                            new dev.turboism.sdk.cubism.id.DeformerId("warp")),
                    new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                    f.source,
                    parameter,
                    f.model,
                    f.model,
                    () -> {},
                    write -> f.coordinator.mutate(f.binding, write.contribution(() -> false)),
                    f.coordinator,
                    () -> f.binding);
            var original = bridge.snapshot();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(java.util.List.of(0f, 1f))).outcome());
            var bound = bridge.snapshot();
            assertEquals(1, bound.keys().size());
            var positions = bound.base().geometry().positions().stream()
                    .map(p -> new dev.turboism.sdk.cubism.model.Point2(p.x() + 2, p.y() + 3))
                    .toList();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.write(
                                    1,
                                    new dev.turboism.sdk.cubism.model.BlendShapeOperations.Geometry(positions, null)))
                            .outcome());
            var written = bridge.snapshot();
            assertEquals(original.base(), written.base());
            assertEquals(positions, written.keys().get(0).form().geometry().positions());
            f.undo();
            assertEquals(bound, bridge.snapshot());
            f.undo();
            assertEquals(original, bridge.snapshot());
            f.redo();
            f.redo();
            assertEquals(written, bridge.snapshot());
        });
    }

    @Test
    void blendBridgeAllowsCoexistingOrdinaryBindingsAndWritesOpacity() throws Exception {
        edt(f -> {
            f.source.grid.bindings.add(new EditorArtMeshMorphFixture.Definition("axis", false));
            for (int index = 1; index <= 4; index++) {
                f.source.forms.add(
                        new EditorArtMeshMorphFixture.NativeForm(f.source, "ord" + index, f.source.positions));
            }
            var parameter = f.model.parameters.stream()
                    .filter(p -> p.id.equals("m"))
                    .findFirst()
                    .orElseThrow();
            var bridge = BlendShapeBridgeTestFactory.create(
                    f.resolver,
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget.warpDeformer(
                            new dev.turboism.sdk.cubism.id.DeformerId("warp")),
                    new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                    f.source,
                    parameter,
                    f.model,
                    f.model,
                    () -> {},
                    write -> f.coordinator.mutate(f.binding, write.contribution(() -> false)),
                    f.coordinator,
                    () -> f.binding);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(java.util.List.of(0f, 1f))).outcome());
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.writeOpacity(1f, 0f)).outcome());
            var keyFormGuid = bridge.snapshot().keys().get(0).form().formGuid();
            assertEquals(0f, bridge.formOpacities().get(keyFormGuid));
            f.undo();
            assertEquals(1f, bridge.formOpacities().get(keyFormGuid));
        });
    }

    @Test
    void blendBridgeKeepsBaseInvariantAcrossIncrementalMultiKeyBindsWithOddOrdinaryForms() throws Exception {
        edt(f -> {
            // Simulate 5 ordinary forms (odd count: e.g. 5-key binding) so size/2 would shift on append.
            f.source.grid.bindings.add(new EditorArtMeshMorphFixture.Definition("axis", false));
            for (int i = 1; i <= 4; i++) {
                f.source.forms.add(new EditorArtMeshMorphFixture.NativeForm(f.source, "ord" + i, f.source.positions));
            }
            var parameter = f.model.parameters.stream()
                    .filter(p -> p.id.equals("m"))
                    .findFirst()
                    .orElseThrow();
            parameter.minimum = -1f;
            var bridge = BlendShapeBridgeTestFactory.create(
                    f.resolver,
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget.warpDeformer(
                            new dev.turboism.sdk.cubism.id.DeformerId("warp")),
                    new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                    f.source,
                    parameter,
                    f.model,
                    f.model,
                    () -> {},
                    write -> f.coordinator.mutate(f.binding, write.contribution(() -> false)),
                    f.coordinator,
                    () -> f.binding);
            var originalBase = bridge.snapshot().base().formGuid();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(java.util.List.of(0f, 1f))).outcome());
            assertEquals(originalBase, bridge.snapshot().base().formGuid());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(java.util.List.of(0f, -1f))).outcome());
            assertEquals(originalBase, bridge.snapshot().base().formGuid());
            assertEquals(2, bridge.snapshot().keys().size());
        });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("reviewedVersions")
    void multipleKeysDeferWholeModelRefreshUntilRootCommit(String version) throws Exception {
        edt(f -> {
            f.resolver = f.resolver(version, null, null);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> {
                                f.createWarpOpacity("m", 1, 0);
                                assertEquals(0, f.refreshes, "Source verification must not rebuild the whole model");
                                f.createWarpOpacity("n", 1, .25f);
                                assertEquals(0, f.refreshes, "Multiple keys share the root refresh");
                                assertEquals(
                                        2,
                                        f.warpState().keys.size(),
                                        "Source keys are readable before instance refresh");
                            })
                            .outcome());
            assertEquals(1, f.instanceUpdates);
            assertEquals(1, f.refreshes);
            assertEquals(1, f.position);
            var after = f.warpState();
            f.undo();
            assertTrue(f.warpState().keys.isEmpty());
            f.redo();
            assertTrue(after.sameValues(f.warpState()));
        });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("reviewedVersions")
    void twoIndependentParametersPreserveParentControlsAndOneUndoGroup(String version) throws Exception {
        edt(f -> {
            f.resolver = f.resolver(version, null, null);
            var before = f.warpState();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> {
                                f.createWarpOpacity("m", 1, 0);
                                f.createWarpOpacity("n", .5f, .25f);
                            })
                            .outcome());
            var after = f.warpState();
            assertEquals(2, after.keys.size());
            assertTrue(before.protectedSame(after));
            assertEquals(
                    0, after.stored.get(after.keys.get(0).formGuid()).form().opacity());
            assertEquals(
                    .25f, after.stored.get(after.keys.get(1).formGuid()).form().opacity());
            assertEquals(1, f.position);
            for (int i = 0; i < 3; i++) {
                f.undo();
                assertTrue(before.sameValues(f.warpState()));
                f.redo();
                assertTrue(after.sameValues(f.warpState()));
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"partial", "null", "double-add", "setter", "refresh", "callback"})
    void failedEagerMutationRestoresMembershipAndHistory(String failure) throws Exception {
        edt(f -> {
            var before = f.warpState();
            var history = f.history();
            var result = f.transaction(() -> {
                f.createWarpOpacity("m", 1, 0);
                switch (failure) {
                    case "partial" -> f.partialAdd = true;
                    case "null" -> f.forceNativeNull = true;
                    case "wrong-seed" -> f.wrongSeed = true;
                    case "double-add" -> f.doubleAdd = true;
                    case "setter" ->
                        f.afterMutation = () -> {
                            if (f.mutations == 4) throw new IllegalStateException("setter");
                        };
                    case "refresh" ->
                        f.afterRefresh = () -> {
                            throw new IllegalStateException("refresh");
                        };
                }
                f.createWarpOpacity("n", 1, .3f);
                if (failure.equals("callback")) throw new IllegalStateException("callback");
            });
            assertEquals(ROLLED_BACK, result.outcome());
            assertTrue(before.sameValues(f.warpState()));
            assertEquals(history, f.history());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"snapshot", "listener", "root", "duplicate", "locked", "extended"})
    void admissionRejectsWithoutNativeMutation(String fault) throws Exception {
        edt(f -> {
            switch (fault) {
                case "snapshot" -> f.failSnapshot = true;
                case "listener" -> f.rejectListener = true;
                case "root" -> f.rejectRoot = true;
                case "duplicate" -> f.createWarpOpacity("m", 1, 0);
                case "locked" -> f.source.locked = true;
                case "extended" -> f.source.extended = new Object();
            }
            int writes = f.mutations;
            assertNotEquals(
                    COMMITTED,
                    f.transaction(() -> f.createWarpOpacity("m", 1, 0)).outcome());
            assertEquals(writes, f.mutations);
        });
    }

    @Test
    void invalidInputAndMissingAuthorityNeverMutate() throws Exception {
        edt(f -> {
            assertThrows(IllegalArgumentException.class, () -> f.createWarpOpacity("m", 0, 0));
            assertThrows(IllegalArgumentException.class, () -> f.createWarpOpacity("m", 1, Float.NaN));
            f.resolver = f.resolver("5.3.02", "cubism.editor-model.deformer-form.set-opacity", null);
            assertNotEquals(
                    COMMITTED,
                    f.transaction(() -> f.createWarpOpacity("m", 1, 0)).outcome());
            assertEquals(0, f.mutations);
        });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("reviewedVersions")
    void sourceControlKeysSupportBothDirectionsAndAbsoluteControls(String version) throws Exception {
        edt(f -> {
            f.resolver = f.resolver(version, null, null);
            var parameter = f.model.parameters.get(2);
            parameter.minimum = -30;
            parameter.maximum = 30;
            var controls = java.util.List.of(
                    new dev.turboism.sdk.cubism.model.Point2(1, 2),
                    new dev.turboism.sdk.cubism.model.Point2(3, 4),
                    new dev.turboism.sdk.cubism.model.Point2(5, 6),
                    new dev.turboism.sdk.cubism.model.Point2(7, 8));
            var before = f.warpState();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> {
                                for (float key : new float[] {-30, 30})
                                    EditorWarpMorphAccess.create(
                                            f.resolver,
                                            new dev.turboism.sdk.cubism.id.DeformerId("warp"),
                                            () -> f.currentSource,
                                            f.model,
                                            f.model,
                                            new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                                            key,
                                            null,
                                            controls,
                                            () -> {},
                                            () -> f.coordinator.isCreatedTargetRestored(f.binding, f.source),
                                            contribution -> f.coordinator.mutate(f.binding, contribution),
                                            f::refreshNative);
                            })
                            .outcome());
            var after = f.warpState();
            assertEquals(2, after.keys.size());
            for (var key : after.keys)
                assertEquals(controls, after.stored.get(key.formGuid()).form().controlPoints());
            f.undo();
            assertTrue(before.sameValues(f.warpState()));
            f.redo();
            assertTrue(after.sameValues(f.warpState()));
        });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("reviewedVersions")
    void rollbackAcceptsRemovedWarpOnlyWhenThisRootOwnsItsCreation(String version) throws Exception {
        for (boolean created : new boolean[] {true, false})
            edt(f -> {
                f.resolver = f.resolver(version, null, null);
                f.nativeAbort = true;
                var removed = new java.util.concurrent.atomic.AtomicBoolean();
                var before = f.history();
                var result = f.transaction(() -> {
                    var creation = new dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution(
                            "create",
                            "warp",
                            "Create Warp",
                            (edit, label) -> ((EditorArtMeshMorphFixture.Group) edit)
                                    .add(
                                            new EditorArtMeshMorphFixture.Undo() {
                                                public void undo() {
                                                    removed.set(true);
                                                }

                                                public void redo() {
                                                    removed.set(false);
                                                }
                                            },
                                            true),
                            () -> {},
                            () -> true,
                            () -> removed.set(true),
                            removed::get,
                            java.util.Set.of());
                    if (created) f.coordinator.mutateCreated(f.binding, f.source, creation);
                    else f.coordinator.mutate(f.binding, creation);
                    EditorWarpMorphAccess.create(
                            f.resolver,
                            new dev.turboism.sdk.cubism.id.DeformerId("warp"),
                            () -> {
                                if (removed.get()) throw new IllegalStateException("Deformer reference is stale: warp");
                                return f.source;
                            },
                            f.model,
                            f.model,
                            new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                            1,
                            .5f,
                            null,
                            () -> {},
                            () -> f.coordinator.isCreatedTargetRestored(f.binding, f.source),
                            contribution -> f.coordinator.mutate(f.binding, contribution),
                            f::refreshNative);
                    throw new IllegalStateException("Abort after native Warp morph creation");
                });
                assertEquals(created ? ROLLED_BACK : RECOVERY_FAILED, result.outcome());
                assertTrue(removed.get());
                assertEquals(before, f.history());
            });
    }

    @Test
    void boundWarpDeformerResolvesDefaultBaseCellAndPreservesOrdinaryForms() throws Exception {
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            final var f = new EditorArtMeshMorphFixture();
            f.boundWarp();
            try {
                final var before = f.warpState();
                assertEquals("f4", before.baseGuid);
                assertEquals(9, before.ordinaryGuids.size());

                final var controls = java.util.List.of(
                        new dev.turboism.sdk.cubism.model.Point2(10, 20),
                        new dev.turboism.sdk.cubism.model.Point2(30, 40),
                        new dev.turboism.sdk.cubism.model.Point2(50, 60),
                        new dev.turboism.sdk.cubism.model.Point2(70, 80));

                assertEquals(
                        COMMITTED,
                        f.transaction(() -> {
                                    EditorWarpMorphAccess.create(
                                            f.resolver,
                                            new dev.turboism.sdk.cubism.id.DeformerId("warp"),
                                            () -> f.currentSource,
                                            f.model,
                                            f.model,
                                            new dev.turboism.sdk.cubism.id.ParameterId("Paramm"),
                                            1f,
                                            null,
                                            controls,
                                            () -> {},
                                            () -> f.coordinator.isCreatedTargetRestored(f.binding, f.source),
                                            c -> f.coordinator.mutate(f.binding, c),
                                            f::refreshNative);
                                    f.createWarpOpacity("n", 1f, .25f);
                                })
                                .outcome());

                final var after = f.warpState();
                assertTrue(before.protectedSame(after));
                assertEquals("f4", after.baseGuid);
                assertEquals(2, after.keys.size());
                assertEquals(11, after.formRefs.size());

                f.undo();
                assertTrue(before.sameValues(f.warpState()));
            } catch (Throwable t) {
                failure[0] = t;
            } finally {
                EditorArtMeshMorphFixture.CURRENT.remove();
            }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    @Test
    void warpMorphPreservesConstraintsSyncsExtendedInterpolationAndSupportsRepeatNonZeroDefault() throws Exception {
        edt(f -> {
            final var constraint = new Object();
            f.source.targets.constraints.entries.add(constraint);
            final var ext = new EditorArtMeshMorphFixture.Extended();
            f.source.extensions.add(ext);
            final var param = f.model.parameters.get(2);
            param.repeat = true;
            param.minimum = -1f;
            param.defaultValue = .5f;
            param.maximum = 2f;

            assertThrows(IllegalArgumentException.class, () -> f.createWarpOpacity("m", .5f, .4f));
            assertEquals(0, f.mutations);

            final var before = f.warpState();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> f.createWarpOpacity("m", 0f, .4f)).outcome());
            assertEquals(java.util.List.of(constraint), f.source.targets.constraints.entries);
            assertEquals(1, ext.undoRecorded);
            assertEquals(1, ext.setupCalls);
            assertEquals(1, ext.updateCalls);

            final var snap = f.warpState().snapshot(new dev.turboism.sdk.cubism.id.DeformerId("warp"));
            assertEquals(1, snap.keys().size());
            assertEquals(0f, snap.keys().get(0).keyValue());
            assertEquals(.4f, snap.keys().get(0).form().opacity());

            f.undo();
            assertEquals(1, ext.undoApplied);
            assertEquals(2, ext.setupCalls);
            assertTrue(before.sameValues(f.warpState()));
        });
    }

    private static java.util.stream.Stream<String> reviewedVersions() {
        return dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted();
    }

    private static void edt(Consumer<EditorArtMeshMorphFixture> test) throws Exception {
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                var fixture = new EditorArtMeshMorphFixture();
                fixture.neutralWarp();
                test.accept(fixture);
            } catch (Throwable t) {
                failure[0] = t;
            }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
}
