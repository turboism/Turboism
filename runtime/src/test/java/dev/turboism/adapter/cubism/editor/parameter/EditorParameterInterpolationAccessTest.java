package dev.turboism.adapter.cubism.editor.parameter;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorArtMeshAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.*;
import dev.turboism.mapping.verification.selector.*;
import dev.turboism.sdk.cubism.event.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Real adapter/decoder/coordinator; native methods are deterministic substitutes. */
class EditorParameterInterpolationAccessTest {
    static final String M = "cubism.editor-model.";
    static final ParameterBindingTarget MESH = ParameterBindingTarget.artMesh(new ArtMeshId("Mesh"));
    static final ParameterInterpolation ELLIPSE =
            new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 1, 1);
    static final ParameterInterpolation SNS =
            new ParameterInterpolation(ParameterInterpolation.Method.SNS_CURVE, 2, 1.25f);

    @Test
    void interpolationWritesPublishLifecycleEventsAndHonorBeforeVeto() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ParameterBindingLifecycleEvents lifecycleEvents = new ParameterBindingLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("param.interp.lifecycle.test");
        final var shouldVeto = new java.util.concurrent.atomic.AtomicBoolean(true);
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BeforeVeto:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("blocked-interp");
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

        final Fixture previousCurrent = CURRENT;
        var meshFixture = EditorHostThread.dispatch("init mesh fixture", () -> new Fixture("5.3.02", ""));
        CURRENT = meshFixture;
        try {
            var meshParam = new EditorParameterBindingAccess(
                    meshFixture.resolver,
                    "model",
                    meshFixture,
                    meshFixture,
                    new ParameterId("ParamX"),
                    (id, m) -> {},
                    (id, ms, m, p, t) -> List.of(),
                    (id, ms, m, t) -> meshFixture.source,
                    (m, p) -> meshFixture.source.axes.get(0),
                    meshFixture.coordinator,
                    () -> meshFixture.binding,
                    meshFixture.writer,
                    null,
                    lifecycleEvents,
                    null);

            // 1. Vetoed setInterpolation -> zero mutation, zero semantic admission.
            final var semanticAdmitted = new java.util.concurrent.atomic.AtomicBoolean(false);
            assertThrows(ParameterBindingVetoedException.class, () -> {
                DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admittedOutcome -> {
                            semanticAdmitted.set(true);
                            admittedOutcome.getAsBoolean();
                        },
                        () -> {
                            meshParam.setInterpolation(MESH, SNS);
                            return null;
                        });
            });
            assertFalse(semanticAdmitted.get());
            assertEquals(
                    ParameterInterpolation.Method.LINEAR,
                    meshParam.interpolation(MESH).method());
            assertEquals(List.of("BeforeVeto:SET_INTERPOLATION"), phases);

            // 2. Admitted setInterpolation -> 4-phase lifecycle; idempotent repeat -> zero events.
            phases.clear();
            shouldVeto.set(false);
            meshParam.setInterpolation(MESH, SNS);
            assertEquals(SNS, meshParam.interpolation(MESH));
            assertEquals(
                    List.of(
                            "BeforeVeto:SET_INTERPOLATION",
                            "Before:SET_INTERPOLATION",
                            "On:SET_INTERPOLATION",
                            "After:SET_INTERPOLATION:true"),
                    phases);

            phases.clear();
            meshParam.setInterpolation(MESH, SNS);
            assertTrue(phases.isEmpty(), "idempotent setInterpolation must emit zero lifecycle events");

            // 3. Batch setInterpolations: vetoed & admitted + idempotent repeat.
            var meshBatch = new EditorParameterBindingBatchAccess(
                    meshFixture.resolver,
                    "model",
                    meshFixture,
                    meshFixture,
                    (id, m) -> {},
                    (id, ms, m, t) -> meshFixture.source,
                    (m, p) -> p.value().equals("ParamX")
                            ? meshFixture.source.axes.get(0)
                            : meshFixture.source.axes.get(1),
                    meshFixture.writer,
                    meshFixture.coordinator,
                    () -> meshFixture.binding,
                    null,
                    lifecycleEvents);

            phases.clear();
            shouldVeto.set(true);
            assertThrows(
                    ParameterBindingVetoedException.class,
                    () -> meshBatch.setInterpolations(MESH, Map.of(new ParameterId("ParamX"), ELLIPSE)));
            assertEquals(SNS, meshParam.interpolation(MESH));
            assertEquals(List.of("BeforeVeto:SET_INTERPOLATIONS_BATCH"), phases);

            phases.clear();
            shouldVeto.set(false);
            meshBatch.setInterpolations(MESH, Map.of(new ParameterId("ParamX"), ELLIPSE));
            assertEquals(ELLIPSE, meshParam.interpolation(MESH));
            assertEquals(
                    List.of(
                            "BeforeVeto:SET_INTERPOLATIONS_BATCH",
                            "Before:SET_INTERPOLATIONS_BATCH",
                            "On:SET_INTERPOLATIONS_BATCH",
                            "After:SET_INTERPOLATIONS_BATCH:true"),
                    phases);
        } finally {
            CURRENT = previousCurrent;
        }
    }

    @Test
    void combinedAxesRejectFinalBudgetBeforeMutationAndRollbackBothAxes() {
        EditorHostThread.dispatch("combined interpolation safeguards", () -> {
            var f = new Fixture("5.3.02", "");
            var huge = new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 64, 1);
            assertThrows(IllegalArgumentException.class, () -> f.writeBoth(huge));
            assertEquals(0, f.begins);
            assertEquals(0, f.cacheBuilds);
            var before = f.stored();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("abort combined"), () -> {
                f.writeBoth(ELLIPSE);
                throw new IllegalStateException("abort after combined write");
            });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals(before, f.stored());
            assertTrue(f.source.extensions.isEmpty());
            assertEquals(ParameterInterpolation.Method.LINEAR, f.read(0).method());
            assertEquals(ParameterInterpolation.Method.LINEAR, f.read(1).method());
            return null;
        });
    }

    @Test
    void combinedAxesSkipIdenticalSettingsWithoutRebuild() {
        EditorHostThread.dispatch("combined interpolation no-op", () -> {
            var f = new Fixture("5.3.02", "");
            f.writeBoth(ELLIPSE);
            int begins = f.begins;
            f.writeBoth(ELLIPSE);
            assertEquals(1, f.cacheBuilds);
            assertEquals(begins, f.begins);
            return null;
        });
    }

    @Test
    void combinedAxesBuildOneCacheAndPreserveHistory() {
        EditorHostThread.dispatch("combined interpolation", () -> {
            var f = new Fixture("5.3.02", "");
            var before = f.stored();
            f.access.writeMany(
                    f.source,
                    f,
                    MESH,
                    Map.of(f.source.axes.get(0).guid, ELLIPSE, f.source.axes.get(1).guid, ELLIPSE),
                    () -> {
                        if (!f.current) throw new IllegalStateException("stale");
                    },
                    f.coordinator,
                    f.binding);
            assertEquals(1, f.cacheBuilds);
            assertEquals(25, f.source.extension().grid.rows().size());
            assertEquals(before, f.stored());
            f.edit.undo();
            assertTrue(f.source.extensions.isEmpty());
            f.edit.redo();
            assertEquals(25, f.source.extension().grid.rows().size());
            assertEquals(before, f.stored());
            assertEquals(ELLIPSE, f.read(0));
            assertEquals(ELLIPSE, f.read(1));
            return null;
        });
    }

    @Test
    void composedNativeUndoRedoRefreshesWholeModelOnceAfterAllChildren() {
        EditorHostThread.dispatch("interpolation root history refresh", () -> {
            var f = new Fixture("5.3.02", "");
            var before = f.stored();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("XY ellipse"), () -> {
                f.write(0, ELLIPSE);
                f.write(1, ELLIPSE);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            f.modelUpdates = 0;
            f.edit.undo();
            assertEquals(1, f.modelUpdates, "root Undo must refresh after every child has restored its cache");
            assertEquals(before, f.stored());
            assertTrue(f.source.extensions.isEmpty());
            f.edit.redo();
            assertEquals(2, f.modelUpdates, "root Redo must add one whole-model refresh");
            assertEquals(before, f.stored());
            assertEquals(25, f.source.extension().grid.rows().size());
            return null;
        });
    }

    @Test
    void composedInterpolationRebuildsLocalCachesButUpdatesModelOnlyAtCommit() {
        EditorHostThread.dispatch("coalesced interpolation refresh", () -> {
            var f = new Fixture("5.3.02", "");
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("XY ellipse"), () -> {
                f.write(0, ELLIPSE);
                assertEquals(15, f.source.extension().grid.rows().size());
                assertEquals(0, f.modelUpdates, "source-local cache verification must not refresh the whole model");
                f.write(1, ELLIPSE);
                assertEquals(2, f.cacheBuilds, "sequential axes rebuild twice");
                assertEquals(25, f.source.extension().grid.rows().size());
                assertEquals(0, f.modelUpdates);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(1, f.modelUpdates);
            var standalone = new Fixture("5.3.02", "");
            standalone.write(0, ELLIPSE);
            assertEquals(1, standalone.modelUpdates, "standalone authoring must still update at its commit");
            return null;
        });
    }

    @Test
    void commitsInOneRootAndNativeUndoRedoRestoresSettingsAndCache() {
        EditorHostThread.dispatch("interpolation root", () -> {
            var f = new Fixture("5.3.02", "");
            var original = f.stored();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("XY ellipse"), () -> {
                f.write(0, ELLIPSE);
                f.write(1, ELLIPSE);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(1, f.begins);
            assertEquals(original, f.stored());
            assertEquals(25, f.source.extension().grid.rows().size());
            f.edit.undo();
            assertEquals(original, f.stored());
            assertTrue(f.source.extensions.isEmpty());
            assertEquals(ParameterInterpolation.Method.LINEAR, f.read(0).method());
            f.edit.redo();
            assertEquals(ELLIPSE, f.read(0));
            assertEquals(ELLIPSE, f.read(1));
            assertEquals(25, f.source.extension().grid.rows().size());
            return null;
        });
    }

    @Test
    void cacheFailureCollateralMutationAndRejectedUndoNeverCommit() {
        EditorHostThread.dispatch("interpolation failure", () -> {
            for (String failure : List.of(
                    "cache", "source", "other-axis", "count", "illegal", "admission", "listener", "root-listener"))
                for (boolean nativeAbort : List.of(false, true)) {
                    var f = new Fixture("5.3.02", "");
                    var before = f.stored();
                    f.failure = failure;
                    f.nativeAbort = nativeAbort;
                    var result =
                            f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("failed ellipse"), () -> {
                                f.write(0, ELLIPSE);
                                return null;
                            });
                    assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome(), failure);
                    assertEquals(before, f.stored());
                    assertEquals(ParameterInterpolation.Method.LINEAR, f.read(0).method());
                    assertEquals(ParameterInterpolation.Method.LINEAR, f.read(1).method());
                    assertTrue(f.source.extensions.isEmpty());
                    assertTrue(f.history.isEmpty());
                }
            return null;
        });
    }

    @Test
    void abortAfterChangingExistingCacheRestoresItsExactPositionsAndGuidBank() {
        EditorHostThread.dispatch("existing cache rollback", () -> {
            var f = new Fixture("5.3.02", "");
            f.write(0, ELLIPSE);
            var ext = f.source.extension();
            var cacheBefore = ext.forms.stream()
                    .map(form -> Arrays.toString(form.positions()))
                    .toList();
            var guids = ext.forms.stream().map(form -> form.guid()).toList();
            f.nativeAbort = false;
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("abort cache edit"), () -> {
                f.write(1, ELLIPSE);
                throw new IllegalStateException("abort after cache update");
            });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals(
                    cacheBefore,
                    f.source.extension().forms.stream()
                            .map(form -> Arrays.toString(form.positions()))
                            .toList());
            assertEquals(
                    guids,
                    f.source.extension().forms.stream().map(form -> form.guid()).toList());
            assertEquals(ParameterInterpolation.Method.LINEAR, f.read(1).method());
            return null;
        });
    }

    /**
     * The interpolation guard admits every generation whose Editor-model record carries
     * the capability and refuses the ones that do not. The fully composed write also needs
     * the ArtMesh authoring read, whose own admission set is narrower today, so this
     * asserts the interpolation admission decision itself rather than the end state.
     */
    @Test
    void admitsEveryGenerationItsRecordAdmits() {
        EditorHostThread.dispatch("interpolation version coverage", () -> {
            final String refused = "Native interpolation requires exact verified evidence";
            for (String version : EditorParameterInterpolationSelectorContract.SUPPORTED_CUBISM_VERSIONS) {
                var f = new Fixture(version, "");
                try {
                    f.write(0, ELLIPSE);
                    assertEquals(
                            ParameterInterpolation.Method.ELLIPSE, f.read(0).method(), version);
                } catch (UnsupportedOperationException dependency) {
                    assertFalse(
                            String.valueOf(dependency.getMessage()).startsWith(refused),
                            version + " must not be refused by the interpolation guard");
                }
            }
            var unadmitted = new Fixture("5.4.00", "");
            assertTrue(assertThrows(UnsupportedOperationException.class, () -> unadmitted.write(0, ELLIPSE))
                    .getMessage()
                    .startsWith(refused));
            return null;
        });
    }

    @Test
    void rejectsUnverifiedVersionMissingSelectorOversizedCacheAndStaleSourceBeforeEdit() {
        EditorHostThread.dispatch("interpolation admission", () -> {
            for (var f : List.of(
                    new Fixture("5.4.00", ""), new Fixture("5.3.02", M + "extended-interpolation.update-forms"))) {
                assertThrows(UnsupportedOperationException.class, () -> f.write(0, ELLIPSE));
                assertEquals(0, f.begins);
            }
            var f = new Fixture("5.3.02", "");
            f.source.axes.get(1).type = NativeType.ELLIPSE;
            f.source.axes.get(1).inserts = 64;
            assertThrows(
                    IllegalArgumentException.class,
                    () -> f.write(0, new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 64, 1)));
            assertEquals(0, f.begins);
            f.source.axes.get(1).type = NativeType.LINEAR;
            f.current = false;
            assertThrows(IllegalStateException.class, () -> f.write(0, ELLIPSE));
            assertEquals(0, f.begins);
            return null;
        });
    }

    @Test
    void snsCurveRoundTripsUndoRedoAndRequiresThreeSourceKeys() {
        EditorHostThread.dispatch("sns curve authoring", () -> {
            var f = new Fixture("5.3.02", "");
            var before = f.stored();
            f.write(0, SNS);
            assertEquals(SNS, f.read(0));
            assertEquals(21, f.source.extension().grid.rows().size());
            assertEquals(before, f.stored());
            f.edit.undo();
            assertEquals(ParameterInterpolation.Method.LINEAR, f.read(0).method());
            assertTrue(f.source.extensions.isEmpty());
            f.edit.redo();
            assertEquals(SNS, f.read(0));
            assertEquals(21, f.source.extension().grid.rows().size());

            var twoKey = new Fixture("5.3.02", "");
            twoKey.source.axes.get(0).keys.remove(2);
            assertThrows(IllegalArgumentException.class, () -> twoKey.write(0, SNS));
            assertThrows(IllegalArgumentException.class, () -> twoKey.write(0, ELLIPSE));
            assertEquals(0, twoKey.begins);
            return null;
        });
    }

    @Test
    void morphBearingArtMeshPreservesMorphExtendedCacheAndRollsBackOnMorphCorruption() {
        EditorHostThread.dispatch("morph bearing interpolation", () -> {
            var f = new Fixture("5.3.02", "");
            f.source.targets.targets.add(new Target(new Guid("f0"), 1.0f));
            f.source.extendedMorphSet = new ExtendedMorphSet(true, false);
            var before = f.stored();
            assertFalse(before.morphKeys().isEmpty());

            f.write(0, ELLIPSE);
            assertEquals(ELLIPSE, f.read(0));
            assertTrue(f.source.extension().enabled());
            assertEquals(
                    1, f.source.extension().getMorphTargetExtendedKeyforms().size());
            assertEquals(before, f.stored());

            // Reverting ordinary axis to LINEAR keeps extension enabled when morph extended interpolation is enabled.
            var linear = new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0f);
            f.write(0, linear);
            assertEquals(linear, f.read(0));
            assertTrue(f.source.extension().enabled());

            // Corrupting a morph extended keyform during update triggers rollback.
            var failing = new Fixture("5.3.02", "");
            failing.source.targets.targets.add(new Target(new Guid("f0"), 1.0f));
            failing.source.extendedMorphSet = new ExtendedMorphSet(true, false);
            failing.failure = "morph-cache";
            var result = failing.coordinator.execute(
                    failing.binding, AuthoringTransactionOptions.of("corrupt morph cache"), () -> {
                        failing.write(0, ELLIPSE);
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals(ParameterInterpolation.Method.LINEAR, failing.read(0).method());
            return null;
        });
    }

    @Test
    void editorParameterInterpolationAccessContainsZeroRawReflection() throws Exception {
        final java.nio.file.Path sourcePath = java.nio.file.Path.of(
                "src/main/java/dev/turboism/adapter/cubism/editor/parameter/EditorParameterInterpolationAccess.java");
        final String source = java.nio.file.Files.readString(sourcePath);
        assertFalse(source.contains("java.lang.reflect.Method"), "must not import java.lang.reflect.Method");
        assertFalse(source.contains(".getMethod("), "must not call Class#getMethod");
        assertFalse(source.contains(".getDeclaredMethod("), "must not call Class#getDeclaredMethod");
        assertFalse(source.contains("invokeOptionalNoArg"), "must not retain invokeOptionalNoArg");
    }

    @Test
    void ordinaryDiagnosticsReportIllegalAndExtendedKeysAndFailClosedOnUnreviewedVersion() {
        EditorHostThread.dispatch("ordinary interpolation diagnostics", () -> {
            var f = new Fixture("5.3.02", "");
            var param0 = f.source.axes.get(0).guid;
            var before = f.access.readDiagnostics(MESH, f.source, param0);
            assertEquals(ParameterInterpolation.Method.LINEAR, before.settings().method());
            assertFalse(before.illegal());
            assertFalse(before.containsIllegal());
            assertFalse(before.enabled());
            assertTrue(before.extendedKeys().isEmpty());

            f.write(0, ELLIPSE);
            var enabled = f.access.readDiagnostics(MESH, f.source, param0);
            assertEquals(ELLIPSE, enabled.settings());
            assertTrue(enabled.enabled());
            assertFalse(enabled.illegal());
            assertFalse(enabled.containsIllegal());
            assertEquals(5, enabled.extendedKeys().size());

            f.failure = "illegal";
            var illegal = f.access.readDiagnostics(MESH, f.source, param0);
            assertTrue(illegal.illegal());
            assertTrue(illegal.containsIllegal());
            f.failure = "";

            var unverified = new Fixture("5.4.00", "");
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> unverified.access.readDiagnostics(
                            MESH, unverified.source, unverified.source.axes.get(0).guid));
            return null;
        });
    }

    @Test
    void blendShapeWriteRemoveBakeRejectsIllegalAndBudgetAndPreservesOrdinaryInterpolation() {
        EditorHostThread.dispatch("blendshape interpolation lifecycle", () -> {
            var f = new Fixture("5.3.02", "");
            var morphGuid = new Guid("morph");
            f.source.targets.targets.add(new Target(new Guid("f0"), 1.0f));
            f.source.targets.targets.add(new Target(new Guid("f0"), 0.5f));
            f.source.extendedMorphSet = new ExtendedMorphSet(false, false);

            // Budget rejection before any mutation (65 intervals * 64 inserts = 4160 > MAX_GRID_FORMS 4096)
            var budgetFixture = new Fixture("5.3.02", "");
            for (int i = 1; i <= 65; i++) {
                budgetFixture.source.targets.targets.add(new Target(new Guid("f0"), i / 65.0f));
            }
            budgetFixture.source.extendedMorphSet = new ExtendedMorphSet(false, false);
            var huge = new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 64, 1.0f);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> budgetFixture.access.writeBlendShape(
                            budgetFixture.source,
                            budgetFixture,
                            MESH,
                            morphGuid,
                            huge,
                            () -> {},
                            budgetFixture.coordinator,
                            budgetFixture.binding));
            assertEquals(0, budgetFixture.begins);

            // Write ordinary interpolation first so we verify bake preserves it
            f.write(0, ELLIPSE);
            assertEquals(ELLIPSE, f.read(0));

            // Write BlendShape extended interpolation
            var blendSetting = new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 2, 1.5f);
            f.source.extendedMorphSet.extendedKeys.put(morphGuid, List.of(0.0f, 0.25f, 0.5f, 0.75f, 1.0f));
            f.access.writeBlendShape(f.source, f, MESH, morphGuid, blendSetting, () -> {}, f.coordinator, f.binding);
            var diag = f.access.readBlendShapeDiagnostics(f.source, morphGuid);
            assertEquals(blendSetting, diag.settings());
            assertTrue(diag.enabled());
            assertFalse(diag.illegal());
            assertEquals(List.of(0.0f, 0.25f, 0.5f, 0.75f, 1.0f), diag.extendedKeys());

            // Illegal bake must be rejected before mutation
            f.source.extendedMorphSet.settings.get(morphGuid).illegal = true;
            int beginsBeforeIllegalBake = f.begins;
            assertThrows(
                    IllegalStateException.class,
                    () -> f.access.bakeBlendShape(f.source, f, MESH, () -> {}, f.coordinator, f.binding));
            assertEquals(beginsBeforeIllegalBake, f.begins);
            f.source.extendedMorphSet.settings.get(morphGuid).illegal = false;

            // Valid bake clears BlendShape setting while preserving ordinary ELLIPSE interpolation
            f.access.bakeBlendShape(f.source, f, MESH, () -> {}, f.coordinator, f.binding);
            assertEquals(
                    ParameterInterpolation.Method.LINEAR,
                    f.access.readBlendShape(f.source, morphGuid).method());
            assertEquals(ELLIPSE, f.read(0));

            // Write again and removeBlendShape
            f.access.writeBlendShape(f.source, f, MESH, morphGuid, blendSetting, () -> {}, f.coordinator, f.binding);
            assertEquals(blendSetting, f.access.readBlendShape(f.source, morphGuid));
            f.access.removeBlendShape(f.source, f, MESH, morphGuid, () -> {}, f.coordinator, f.binding);
            assertEquals(
                    ParameterInterpolation.Method.LINEAR,
                    f.access.readBlendShape(f.source, morphGuid).method());
            return null;
        });
    }

    @Test
    void warpAndRotationDeformersSupportInterpolationSnsBudgetAndRollback() {
        EditorHostThread.dispatch("deformer interpolation", () -> {
            for (ParameterBindingTarget target : List.of(
                    ParameterBindingTarget.warpDeformer(new DeformerId("WarpA")),
                    ParameterBindingTarget.rotationDeformer(new DeformerId("RotA")))) {
                var f = new DeformerFixture(target, "5.3.02", "");
                // Single-axis SNS_CURVE
                f.write(0, SNS);
                assertEquals(SNS, f.read(0));
                assertEquals(21, f.source.extension().grid.rows().size());
                assertTrue(f.deformerPaletteRefreshes > 0);
                assertEquals(0, f.partPaletteRefreshes);

                // Undo / Redo restores deformer state and refreshes deformer palette
                f.edit.undo();
                assertEquals(ParameterInterpolation.Method.LINEAR, f.read(0).method());
                assertTrue(f.source.extensions.isEmpty());
                f.edit.redo();
                assertEquals(SNS, f.read(0));

                // Combined multi-axis write
                f.writeBoth(ELLIPSE);
                assertEquals(ELLIPSE, f.read(0));
                assertEquals(ELLIPSE, f.read(1));
                assertEquals(25, f.source.extension().grid.rows().size());

                // Oversized budget rejected before opening Undo
                int beginsBefore = f.begins;
                var huge = new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 64, 1);
                assertThrows(IllegalArgumentException.class, () -> f.writeBoth(huge));
                assertEquals(beginsBefore, f.begins);

                // Rollback on abort restores prior state
                var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("abort deformer"), () -> {
                    f.write(0, SNS);
                    throw new IllegalStateException("abort");
                });
                assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                assertEquals(ELLIPSE, f.read(0));
            }
            return null;
        });
    }

    @Test
    void parameterBindingAccessDispatchesAllTargetTypesOnEditorThread() {
        var warpTarget = ParameterBindingTarget.warpDeformer(new DeformerId("WarpA"));
        var rotTarget = ParameterBindingTarget.rotationDeformer(new DeformerId("RotA"));
        var meshFixture = EditorHostThread.dispatch("init mesh fixture", () -> new Fixture("5.3.02", ""));
        var warpFixture =
                EditorHostThread.dispatch("init warp fixture", () -> new DeformerFixture(warpTarget, "5.3.02", ""));
        var rotFixture =
                EditorHostThread.dispatch("init rot fixture", () -> new DeformerFixture(rotTarget, "5.3.02", ""));

        assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());

        // Verify ArtMesh via EditorParameterBindingAccess off-EDT
        var meshParam = new EditorParameterBindingAccess(
                meshFixture.resolver,
                "model",
                meshFixture,
                meshFixture,
                new ParameterId("ParamX"),
                (id, m) -> {},
                (id, ms, m, p, t) -> List.of(),
                (id, ms, m, t) -> meshFixture.source,
                (m, p) -> meshFixture.source.axes.get(0),
                meshFixture.coordinator,
                () -> meshFixture.binding,
                meshFixture.writer);
        CURRENT = meshFixture;
        assertEquals(
                ParameterInterpolation.Method.LINEAR,
                meshParam.interpolation(MESH).method());
        meshParam.setInterpolation(MESH, SNS);
        assertEquals(SNS, meshParam.interpolation(MESH));

        // Verify WarpDeformer via EditorParameterBindingAccess + BatchAccess off-EDT
        var warpParam = new EditorParameterBindingAccess(
                warpFixture.resolver,
                "model",
                warpFixture,
                warpFixture,
                new ParameterId("ParamX"),
                (id, m) -> {},
                (id, ms, m, p, t) -> List.of(),
                (id, ms, m, t) -> warpFixture.source,
                (m, p) -> warpFixture.source.axes.get(0),
                warpFixture.coordinator,
                () -> warpFixture.binding,
                warpFixture.writer);
        CURRENT_DEFORMER = warpFixture;
        assertEquals(
                ParameterInterpolation.Method.LINEAR,
                warpParam.interpolation(warpTarget).method());
        warpParam.setInterpolation(warpTarget, ELLIPSE);
        assertEquals(ELLIPSE, warpParam.interpolation(warpTarget));

        var warpBatch = new EditorParameterBindingBatchAccess(
                warpFixture.resolver,
                "model",
                warpFixture,
                warpFixture,
                (id, m) -> {},
                (id, ms, m, t) -> warpFixture.source,
                (m, p) -> p.value().equals("ParamX") ? warpFixture.source.axes.get(0) : warpFixture.source.axes.get(1),
                warpFixture.writer,
                warpFixture.coordinator,
                () -> warpFixture.binding);
        warpBatch.setInterpolations(
                warpTarget, Map.of(new ParameterId("ParamX"), SNS, new ParameterId("ParamY"), ELLIPSE));
        assertEquals(SNS, warpParam.interpolation(warpTarget));

        // Verify RotationDeformer via EditorParameterBindingAccess off-EDT
        var rotParam = new EditorParameterBindingAccess(
                rotFixture.resolver,
                "model",
                rotFixture,
                rotFixture,
                new ParameterId("ParamX"),
                (id, m) -> {},
                (id, ms, m, p, t) -> List.of(),
                (id, ms, m, t) -> rotFixture.source,
                (m, p) -> rotFixture.source.axes.get(0),
                rotFixture.coordinator,
                () -> rotFixture.binding,
                rotFixture.writer);
        CURRENT_DEFORMER = rotFixture;
        assertEquals(
                ParameterInterpolation.Method.LINEAR,
                rotParam.interpolation(rotTarget).method());
        rotParam.setInterpolation(rotTarget, SNS);
        assertEquals(SNS, rotParam.interpolation(rotTarget));
    }

    public enum NativeType {
        LINEAR,
        ELLIPSE,
        SNS_CURVE
    }

    public static class NativeBinding extends Binding {
        NativeType type = NativeType.LINEAR;
        int inserts = 1;
        float scale = 1;

        public NativeType legacy() {
            return NativeType.LINEAR;
        }

        public boolean illegal() {
            return CURRENT.failure.equals("illegal") && type == NativeType.ELLIPSE;
        }

        NativeBinding(String guid) {
            super(guid);
        }

        public NativeType type() {
            return type;
        }

        public void type(NativeType value) {
            type = value;
        }

        public int inserts() {
            return inserts;
        }

        public void inserts(int value) {
            inserts = value;
        }

        public float scale() {
            return scale;
        }

        public void scale(float value) {
            scale = value;
        }
    }

    public static class NativeGrid extends Grid {
        final List<Row> allRows = new ArrayList<>();

        public Binding find(Guid guid) {
            return bindings.stream()
                    .filter(b -> b.guid.equals(guid))
                    .findFirst()
                    .orElse(null);
        }

        public List<Row> rows() {
            return allRows;
        }
    }

    public static class ExtendedMorphSetting {
        NativeType type = NativeType.LINEAR;
        int inserts = 0;
        float scale = 1f;
        boolean illegal = false;

        ExtendedMorphSetting(NativeType type, int inserts, float scale, boolean illegal) {
            this.type = type;
            this.inserts = inserts;
            this.scale = scale;
            this.illegal = illegal;
        }

        public NativeType type() {
            return type;
        }

        public int inserts() {
            return inserts;
        }

        public float scale() {
            return scale;
        }

        public boolean illegal() {
            return illegal;
        }
    }

    public static class ExtendedMorphSet {
        boolean enabled;
        boolean needsSetup;
        boolean containsIllegal;
        final Map<Guid, ExtendedMorphSetting> settings = new LinkedHashMap<>();
        final Map<Guid, List<Float>> extendedKeys = new LinkedHashMap<>();

        ExtendedMorphSet(boolean enabled, boolean needsSetup) {
            this.enabled = enabled;
            this.needsSetup = needsSetup;
        }

        public boolean isExtendedInterpolationEnabled() {
            return enabled;
        }

        public boolean isNeedSetupFormStructure() {
            return needsSetup;
        }

        public boolean containsIllegalSetting() {
            return containsIllegal || settings.values().stream().anyMatch(s -> s.illegal);
        }

        public List<ExtendedMorphSetting> getAllSettings() {
            return List.copyOf(settings.values());
        }

        public ExtendedMorphSetting getSetting(Guid guid) {
            return settings.get(guid);
        }

        public void setSetting(Guid guid, NativeType type, int inserts, float scale) {
            settings.put(guid, new ExtendedMorphSetting(type, inserts, scale, false));
            enabled = settings.values().stream().anyMatch(s -> s.type != NativeType.LINEAR && s.inserts > 0);
        }

        public void removeSetting(Guid guid) {
            settings.remove(guid);
            enabled = settings.values().stream().anyMatch(s -> s.type != NativeType.LINEAR && s.inserts > 0);
        }

        public List<Float> getExtendedKeys(Guid guid) {
            return extendedKeys.getOrDefault(guid, List.of());
        }

        public void bake(Targets morphTargetSet) {
            if (CURRENT != null && CURRENT.source.extension() != null) {
                int idx = 0;
                for (StoredForm mf : CURRENT.source.extension().morphForms) {
                    morphTargetSet.targets.add(new Target(mf.guid(), 0.25f + 0.1f * idx++));
                }
            }
            settings.clear();
            extendedKeys.clear();
            enabled = false;
        }
    }

    public static class NativeSource extends Source {
        final List<NativeBinding> axes = new ArrayList<>();
        final List<Object> extensions = new ArrayList<>();
        final NativeGrid nativeGrid = new NativeGrid();
        ExtendedMorphSet extendedMorphSet;

        NativeSource() {
            targets.targets.clear();
            for (var old : grid.bindings) {
                var n = new NativeBinding(old.guid.text());
                axes.add(n);
            }
            for (var rows : grid.rows.values())
                for (var row : rows)
                    for (var c : row.key().coordinates()) c.binding = axes.get(grid.bindings.indexOf(c.binding));
            grid.bindings.clear();
            grid.bindings.addAll(axes);
            nativeGrid.bindings.clear();
            nativeGrid.bindings.addAll(axes);
            nativeGrid.rows.clear();
            nativeGrid.rows.putAll(grid.rows);
        }

        @Override
        public NativeGrid grid() {
            return nativeGrid;
        }

        public List<Object> extensions() {
            return extensions;
        }

        public ExtendedMorphSet extendedMorphSet() {
            return extendedMorphSet;
        }

        public void add(Object extension, int position) {
            extensions.add(extension);
        }

        public NativeSource handler() {
            return this;
        }

        public Undo snapshot(String label) {
            return new Undo(CURRENT);
        }

        Extension extension() {
            return extensions.stream()
                    .filter(Extension.class::isInstance)
                    .map(Extension.class::cast)
                    .findFirst()
                    .orElse(null);
        }

        public Binding find(Guid guid) {
            return grid.bindings.stream()
                    .filter(b -> b.guid.equals(guid))
                    .findFirst()
                    .orElse(null);
        }
    }

    public static class Extension {
        final NativeSource owner;
        NativeGrid grid;
        List<StoredForm> forms = new ArrayList<>();
        List<StoredForm> morphForms = new ArrayList<>();
        boolean enabled;
        int morphFormSeq;

        public Extension(NativeSource owner) {
            this.owner = owner;
        }

        public NativeSource owner() {
            return owner;
        }

        public boolean enabled() {
            return enabled;
        }

        public NativeGrid grid() {
            return grid;
        }

        public List<StoredForm> forms() {
            return forms;
        }

        public List<StoredForm> getMorphTargetExtendedKeyforms() {
            return morphForms;
        }

        public ExtendedMorphSet getExtendedKeyformMorphTargetSet() {
            return owner.extendedMorphSet;
        }

        public void setup(boolean reset, boolean ignored) {
            CURRENT.cacheBuilds++;
            grid = new NativeGrid();
            grid.bindings.clear();
            for (var b : owner.axes) {
                var generated = new NativeBinding(b.guid.text());
                generated.keys.clear();
                for (int i = 0; i < b.keys.size() - 1; i++) {
                    generated.keys.add(b.keys.get(i));
                    if (b.type != NativeType.LINEAR)
                        for (int j = 1; j <= b.inserts; j++)
                            generated.keys.add(
                                    b.keys.get(i) + (b.keys.get(i + 1) - b.keys.get(i)) * j / (b.inserts + 1));
                }
                generated.keys.add(b.keys.get(b.keys.size() - 1));
                grid.bindings.add(generated);
            }
            for (float x : grid.bindings.get(0).keys)
                for (float y : grid.bindings.get(1).keys) {
                    int index = grid.allRows.size();
                    grid.allRows.add(new Row(
                            new AccessKey(List.of(
                                    new Coordinate(grid.bindings.get(0), x), new Coordinate(grid.bindings.get(1), y))),
                            new Guid(index < 9 ? "f0" : "cached" + index)));
                }
            boolean morphEnabled = owner.extendedMorphSet != null && owner.extendedMorphSet.enabled;
            enabled = owner.axes.stream().anyMatch(b -> b.type != NativeType.LINEAR && b.inserts > 0) || morphEnabled;
            forms = new ArrayList<>();
            for (int i = 9; i < grid.allRows.size(); i++) forms.add(new StoredForm("cached" + i, i));
            morphForms = new ArrayList<>();
            if (morphEnabled) {
                morphForms.add(new StoredForm("morph-cached-" + (morphFormSeq++), 0));
            }
            if (CURRENT.failure.equals("count")) grid.allRows.remove(0);
        }

        public boolean update(boolean force) {
            if (CURRENT.failure.equals("cache")) {
                forms.get(0).positions[0] = 123;
                throw new IllegalStateException("partial native cache update");
            }
            if (CURRENT.failure.equals("morph-cache")) {
                morphForms.get(0).positions[0] = Float.NaN;
                return true;
            }
            if (CURRENT.failure.equals("source")) owner.forms.get(0).positions[0] = 123;
            if (CURRENT.failure.equals("other-axis")) owner.axes.get(1).type = NativeType.ELLIPSE;
            return true;
        }
    }

    public static class Fields {
        public static final NativeType LINEAR = NativeType.LINEAR,
                ELLIPSE = NativeType.ELLIPSE,
                SNS_CURVE = NativeType.SNS_CURVE;
    }

    public static class FormReads {
        public float opacity() {
            return 1;
        }
    }

    record Saved(
            List<ParameterInterpolation> settings,
            List<Object> extensions,
            NativeGrid cacheGrid,
            List<StoredForm> cacheForms,
            boolean enabled,
            List<float[]> positions) {
        static Saved capture(Fixture f) {
            var e = f.source.extension();
            return new Saved(
                    f.source.axes.stream()
                            .map(b -> new ParameterInterpolation(
                                    ParameterInterpolation.Method.valueOf(b.type.name()), b.inserts, b.scale))
                            .toList(),
                    List.copyOf(f.source.extensions),
                    e == null ? null : e.grid,
                    e == null ? List.of() : List.copyOf(e.forms),
                    e != null && e.enabled,
                    f.source.forms.stream().map(form -> form.positions.clone()).toList());
        }

        void restore(Fixture f) {
            for (int i = 0; i < settings.size(); i++) {
                var s = settings.get(i);
                var b = f.source.axes.get(i);
                b.type = NativeType.valueOf(s.method().name());
                b.inserts = s.insertPointCount();
                b.scale = s.angleScale();
            }
            // Native ALL_EDIT restores source settings/forms, not extension structure or caches.
            for (int i = 0; i < positions.size(); i++)
                f.source.forms.get(i).positions = positions.get(i).clone();
        }
    }

    public interface Listener {
        void changed(Object event);
    }

    public static class Undo {
        final Fixture f;
        final Saved before;
        Saved after;
        final List<Listener> listeners = new ArrayList<>();

        Undo(Fixture f) {
            this.f = f;
            before = Saved.capture(f);
        }

        public boolean listen(Listener listener) {
            if (f.failure.equals("listener")) return false;
            listeners.add(listener);
            return true;
        }

        public void undo() {
            if (after == null) after = Saved.capture(f);
            before.restore(f);
            listeners.forEach(l -> l.changed(this));
        }

        public void redo() {
            after.restore(f);
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static class StructuralUndo extends Undo {
        final NativeSource source;
        final Extension extension;

        public StructuralUndo(NativeSource source, Extension extension, int index, boolean add) {
            super(CURRENT);
            this.source = source;
            this.extension = extension;
        }

        public StructuralUndo forceRedo() {
            redo();
            return this;
        }

        @Override
        public void undo() {
            source.extensions.remove(extension);
        }

        @Override
        public void redo() {
            source.extensions.add(extension);
        }
    }

    public static class SimpleUndo extends Undo {
        public SimpleUndo(String label, Object target, Object ignored) {
            super(CURRENT);
        }
    }

    public static class CompositeUndo extends Undo {
        final List<Undo> children = new ArrayList<>();

        public CompositeUndo(String label) {
            super(CURRENT);
        }

        public void add(Undo undo) {
            children.add(undo);
        }

        @Override
        public void undo() {
            for (int i = children.size() - 1; i >= 0; i--) children.get(i).undo();
            listeners.forEach(l -> l.changed(this));
        }

        @Override
        public void redo() {
            children.forEach(Undo::redo);
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static class Edit extends Undo {
        final List<Undo> undos = new ArrayList<>();

        Edit() {
            super(CURRENT);
        }

        @Override
        public boolean listen(Listener listener) {
            return !f.failure.equals("root-listener") && super.listen(listener);
        }

        public boolean add(Undo undo, boolean significant) {
            if (CURRENT.failure.equals("admission")) return false;
            if (!undos.isEmpty()) undos.get(undos.size() - 1).after = Saved.capture(CURRENT);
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
            undos.forEach(Undo::redo);
            listeners.forEach(l -> l.changed(this));
        }
    }

    static Fixture CURRENT;

    public static class Fixture implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public void undoEditGroup(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        expected,
                final Object edit) {}

        final NativeSource source = new NativeSource();
        final List<HistoryEntry> history = new ArrayList<>();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "interpolation-test", "document", 1, "model", 1, Thread.currentThread());
        final VerifiedMemberResolver resolver;
        final EditorAuthoringWriter writer;
        final EditorParameterInterpolationAccess access;
        Edit edit;
        int begins, modelUpdates, cacheBuilds;
        boolean current = true, nativeAbort = true;
        String failure = "";

        Fixture(String version, String missing) {
            CURRENT = this;
            resolver = resolver(version, missing);
            writer = new CoordinatorAuthoringWriter(coordinator, resolver, () -> binding);
            access = new EditorParameterInterpolationAccess(resolver, writer);
        }

        void writeBoth(ParameterInterpolation settings) {
            CURRENT = this;
            access.writeMany(
                    source,
                    this,
                    MESH,
                    Map.of(source.axes.get(0).guid, settings, source.axes.get(1).guid, settings),
                    () -> {
                        if (!current) throw new IllegalStateException("stale");
                    },
                    coordinator,
                    binding);
        }

        void write(int axis, ParameterInterpolation s) {
            CURRENT = this;
            access.write(
                    source,
                    this,
                    MESH,
                    source.axes.get(axis).guid,
                    s,
                    () -> {
                        if (!current) throw new IllegalStateException("stale");
                    },
                    coordinator,
                    binding);
        }

        ParameterInterpolation read(int axis) {
            return access.read(MESH, source, source.axes.get(axis).guid);
        }

        ArtMeshAuthoringSnapshot stored() {
            return new EditorArtMeshAuthoringReadAccess(resolver).read(new ArtMeshId("Mesh"), source);
        }

        public static Fixture instance() {
            return CURRENT;
        }

        public Fixture pack() {
            return this;
        }

        public void update() {
            modelUpdates++;
        }

        public void refresh(boolean immediate) {}

        public Object unexpected() {
            throw new AssertionError("unused selector");
        }

        public boolean isCurrent(EditorAuthoringTransactionCoordinator.Binding b) {
            return current && b.equals(binding);
        }

        public HistorySnapshot history(EditorAuthoringTransactionCoordinator.Binding b) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    history.size(),
                    history.size(),
                    List.copyOf(history),
                    !history.isEmpty(),
                    false,
                    "document",
                    "manager");
        }

        public Object beginEdit(EditorAuthoringTransactionCoordinator.Binding b, String label) {
            begins++;
            edit = new Edit();
            return edit;
        }

        public void endEdit(EditorAuthoringTransactionCoordinator.Binding b, Object edit, boolean abort) {
            if (abort) {
                if (nativeAbort) this.edit.undo();
            } else {
                this.edit.undos.get(this.edit.undos.size() - 1).after = Saved.capture(this);
                history.add(new HistoryEntry(history.size(), "interpolation", true));
            }
        }

        public void refresh(EditorAuthoringTransactionCoordinator.Binding b, Set<EditorRefreshRequirement> r) {
            if (r.contains(EditorRefreshRequirement.MODEL_INSTANCES)) update();
        }

        public Optional<String> committedHistoryEntryId(
                EditorAuthoringTransactionCoordinator.Binding b,
                HistorySnapshot before,
                HistorySnapshot after,
                String id,
                String label) {
            return Optional.of("interpolation");
        }

        public String diagnosticId(String code, Throwable failure) {
            return code;
        }
    }

    static VerifiedMemberResolver resolver(String version, String missing) {
        Map<String, StaticSelector> aliases = new LinkedHashMap<>();
        for (var s : selectors()) aliases.put(s.alias(), s);
        for (String alias : EditorParameterInterpolationSelectorContract.REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, Fixture.class, "unexpected"));
        for (String alias : EditorParameterInterpolationSelectorContract.MORPH_CACHE_ALIASES)
            aliases.putIfAbsent(alias, method(alias, Fixture.class, "unexpected"));
        for (String alias : EditorParameterBindingWriteSelectorContract.REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, Fixture.class, "unexpected"));
        aliases.put(
                M + "keyform-binding.legacy-type",
                method(M + "keyform-binding.legacy-type", NativeBinding.class, "legacy"));
        aliases.put(
                M + "keyform-binding.illegal-extended",
                method(M + "keyform-binding.illegal-extended", NativeBinding.class, "illegal"));
        for (String[] spec :
                List.of(new String[] {"extended-type", "type"}, new String[] {"insert-count", "inserts"}, new String[] {
                    "extended-scale", "scale"
                })) {
            aliases.put(
                    M + "keyform-binding." + spec[0],
                    method(M + "keyform-binding." + spec[0], NativeBinding.class, spec[1]));
            Class<?> arg =
                    spec[1].equals("type") ? NativeType.class : spec[1].equals("inserts") ? int.class : float.class;
            aliases.put(
                    M + "keyform-binding.set-" + spec[0],
                    method(M + "keyform-binding.set-" + spec[0], NativeBinding.class, spec[1], arg));
        }
        for (String[] spec :
                List.of(new String[] {"linear", "LINEAR"}, new String[] {"ellipse", "ELLIPSE"}, new String[] {
                    "sns-curve", "SNS_CURVE"
                }))
            aliases.put(
                    M + "extended-type." + spec[0],
                    StaticSelector.field(
                            M + "extended-type." + spec[0],
                            Fields.class.getName().replace('.', '/'),
                            spec[1],
                            "L" + NativeType.class.getName().replace('.', '/') + ";",
                            25));
        aliases.put(
                M + "extended-interpolation.class",
                StaticSelector.classSelector(
                        M + "extended-interpolation.class",
                        Extension.class.getName().replace('.', '/')));
        aliases.put(
                M + "group-undo.create",
                StaticSelector.constructor(
                        M + "group-undo.create",
                        CompositeUndo.class.getName().replace('.', '/'),
                        "(Ljava/lang/String;)V",
                        1));
        aliases.put(
                M + "simple-undo.create",
                StaticSelector.constructor(
                        M + "simple-undo.create",
                        SimpleUndo.class.getName().replace('.', '/'),
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        1));
        aliases.put(
                "cubism.texture-atlas.group-undo.add",
                method("cubism.texture-atlas.group-undo.add", CompositeUndo.class, "add", Undo.class));
        aliases.put(
                "cubism.texture-atlas.undo.force-redo",
                method("cubism.texture-atlas.undo.force-redo", StructuralUndo.class, "forceRedo"));
        aliases.put(
                M + "undo-add-remove-extension.create",
                StaticSelector.constructor(
                        M + "undo-add-remove-extension.create",
                        StructuralUndo.class.getName().replace('.', '/'),
                        "(L" + NativeSource.class.getName().replace('.', '/') + ";L"
                                + Extension.class.getName().replace('.', '/') + ";IZ)V",
                        1));
        aliases.put(
                M + "extended-interpolation.create",
                StaticSelector.constructor(
                        M + "extended-interpolation.create",
                        Extension.class.getName().replace('.', '/'),
                        "(L" + NativeSource.class.getName().replace('.', '/') + ";)V",
                        1));
        for (String[] spec : List.of(
                new String[] {"owner", "owner"},
                new String[] {"enabled", "enabled"},
                new String[] {"grid", "grid"},
                new String[] {"forms", "forms"},
                new String[] {"morph-set", "getExtendedKeyformMorphTargetSet"},
                new String[] {"morph-forms", "getMorphTargetExtendedKeyforms"}))
            aliases.put(
                    M + "extended-interpolation." + spec[0],
                    method(M + "extended-interpolation." + spec[0], Extension.class, spec[1]));
        aliases.put(
                M + "extended-morph-set.class",
                StaticSelector.classSelector(
                        M + "extended-morph-set.class",
                        ExtendedMorphSet.class.getName().replace('.', '/')));
        aliases.put(
                M + "extended-morph-setting.class",
                StaticSelector.classSelector(
                        M + "extended-morph-setting.class",
                        ExtendedMorphSetting.class.getName().replace('.', '/')));
        for (var s : List.of(
                method(M + "extended-morph-set.enabled", ExtendedMorphSet.class, "isExtendedInterpolationEnabled"),
                method(M + "extended-morph-set.needs-setup", ExtendedMorphSet.class, "isNeedSetupFormStructure"),
                method(M + "extended-morph-set.contains-illegal", ExtendedMorphSet.class, "containsIllegalSetting"),
                method(M + "extended-morph-set.setting", ExtendedMorphSet.class, "getSetting", Guid.class),
                method(
                        M + "extended-morph-set.set-setting",
                        ExtendedMorphSet.class,
                        "setSetting",
                        Guid.class,
                        NativeType.class,
                        int.class,
                        float.class),
                method(M + "extended-morph-set.remove-setting", ExtendedMorphSet.class, "removeSetting", Guid.class),
                method(M + "extended-morph-set.extended-keys", ExtendedMorphSet.class, "getExtendedKeys", Guid.class),
                method(M + "extended-morph-set.bake", ExtendedMorphSet.class, "bake", Targets.class),
                method(M + "extended-morph-setting.type", ExtendedMorphSetting.class, "type"),
                method(M + "extended-morph-setting.insert-count", ExtendedMorphSetting.class, "inserts"),
                method(M + "extended-morph-setting.scale", ExtendedMorphSetting.class, "scale"),
                method(M + "extended-morph-setting.illegal", ExtendedMorphSetting.class, "illegal")))
            aliases.put(s.alias(), s);
        for (var s : List.of(
                method(
                        M + "extended-interpolation.setup-forms",
                        Extension.class,
                        "setup",
                        boolean.class,
                        boolean.class),
                method(M + "extended-interpolation.update-forms", Extension.class, "update", boolean.class),
                method(M + "parameter-controllable-source.extensions", NativeSource.class, "extensions"),
                method(M + "parameter-controllable-source.extended-morph-set", NativeSource.class, "extendedMorphSet"),
                method(M + "parameter-source.guid", Binding.class, "guid"),
                method(
                        M + "parameter-controllable-source.add-extension",
                        NativeSource.class,
                        "add",
                        Object.class,
                        int.class),
                method(M + "keyform-grid.find-binding", NativeGrid.class, "find", Guid.class)))
            aliases.put(s.alias(), s);
        return finish(version, missing, aliases);
    }

    static VerifiedMemberResolver finish(String version, String missing, Map<String, StaticSelector> aliases) {
        for (var s : List.of(
                method(M + "keyform-grid.find-binding", NativeGrid.class, "find", Guid.class),
                method(M + "keyform-grid.rows", NativeGrid.class, "rows"),
                method(M + "keyform-grid-row.guid", Row.class, "formGuid"),
                method(M + "drawable-form.opacity", StoredForm.class, "opacity"),
                method(M + "parameter-controllable-source.handler", NativeSource.class, "handler"),
                method(
                        M + "parameter-controllable-handler.create-undo-for-all-edit",
                        NativeSource.class,
                        "snapshot",
                        String.class),
                method(M + "undo.add", Edit.class, "add", Undo.class, boolean.class),
                method(M + "undo.add-listener", Undo.class, "listen", Listener.class),
                method(M + "undo.execute-undo", Undo.class, "undo"),
                method(M + "undo.group-undo", Undo.class, "undo"),
                method(M + "model-source.update-instances", Fixture.class, "update"),
                method(M + "app-controller.complete-pack", Fixture.class, "pack"),
                method(M + "complete-pack.update-parameter", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.update-part-palette", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.update-deformer-palette", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.repaint-canvas", Fixture.class, "refresh", boolean.class)))
            aliases.put(s.alias(), s);
        aliases.put(
                M + "app-controller.instance",
                StaticSelector.staticMethod(
                        M + "app-controller.instance",
                        Fixture.class.getName().replace('.', '/'),
                        "instance",
                        "()L" + Fixture.class.getName().replace('.', '/') + ";",
                        9));
        aliases.put(
                M + "undo-listener.class",
                StaticSelector.classSelector(
                        M + "undo-listener.class", Listener.class.getName().replace('.', '/')));
        var caps = new HashSet<>(EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS);
        caps.add(EditorParameterInterpolationSelectorContract.READ_CAPABILITY_ID);
        caps.add(EditorParameterInterpolationSelectorContract.CAPABILITY_ID);
        caps.add(EditorParameterBindingWriteSelectorContract.ART_MESH_CAPABILITY_ID);
        caps.add(EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID);
        return TestVerifiedResolvers.create(
                version,
                EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                caps,
                aliases.values().stream()
                        .filter(s -> !s.alias().equals(missing))
                        .toList(),
                Fixture.class.getClassLoader());
    }

    public static class DeformerForm {
        final Guid guid;
        float[] warpPositions = new float[] {0, 0, 1, 0, 0, 1, 1, 1};
        float angle = 0f, originX = 0f, originY = 0f, scale = 1f, opacity = 1f;
        boolean reflectX = false, reflectY = false;

        DeformerForm(String id) {
            this.guid = new Guid(id);
        }

        public Guid guid() {
            return guid;
        }

        public float[] positions() {
            return warpPositions;
        }

        public float angle() {
            return angle;
        }

        public float originX() {
            return originX;
        }

        public float originY() {
            return originY;
        }

        public float scale() {
            return scale;
        }

        public boolean reflectX() {
            return reflectX;
        }

        public boolean reflectY() {
            return reflectY;
        }

        public float opacity() {
            return opacity;
        }
    }

    public static class DeformerSource {
        final Guid sourceGuid = new Guid("def-source-0");
        final List<NativeBinding> axes = new ArrayList<>();
        final NativeGrid nativeGrid = new NativeGrid();
        final List<DeformerForm> forms = new ArrayList<>();
        final List<Object> extensions = new ArrayList<>();
        final Targets targets = new Targets();
        ExtendedMorphSet extendedMorphSet;

        DeformerSource() {
            targets.targets.clear();
            var ax0 = new NativeBinding("p0");
            var ax1 = new NativeBinding("p1");
            axes.add(ax0);
            axes.add(ax1);
            nativeGrid.bindings.clear();
            nativeGrid.bindings.addAll(axes);
            var f0 = new DeformerForm("df0");
            forms.add(f0);
            List<Row> f0Rows = new ArrayList<>();
            for (float x : ax0.keys) {
                for (float y : ax1.keys) {
                    var row = new Row(new AccessKey(List.of(new Coordinate(ax0, x), new Coordinate(ax1, y))), f0.guid);
                    f0Rows.add(row);
                    nativeGrid.allRows.add(row);
                }
            }
            nativeGrid.rows.put(f0.guid.text(), f0Rows);
        }

        public Guid guid() {
            return sourceGuid;
        }

        public int rows() {
            return 1;
        }

        public int cols() {
            return 1;
        }

        public boolean quad() {
            return true;
        }

        public float baseAngle() {
            return 0f;
        }

        public List<DeformerForm> forms() {
            return forms;
        }

        public NativeGrid grid() {
            return nativeGrid;
        }

        public List<Object> extensions() {
            return extensions;
        }

        public Targets morphs() {
            return targets;
        }

        public ExtendedMorphSet extendedMorphSet() {
            return extendedMorphSet;
        }

        public DeformerSource handler() {
            return this;
        }

        public DeformerUndo snapshot(String label) {
            return new DeformerUndo(CURRENT_DEFORMER);
        }

        DeformerExtension extension() {
            return extensions.stream()
                    .filter(DeformerExtension.class::isInstance)
                    .map(DeformerExtension.class::cast)
                    .findFirst()
                    .orElse(null);
        }
    }

    public static class DeformerExtension {
        final DeformerSource owner;
        NativeGrid grid;
        List<DeformerForm> forms = new ArrayList<>();
        boolean enabled;

        public DeformerExtension(DeformerSource owner) {
            this.owner = owner;
        }

        public DeformerSource owner() {
            return owner;
        }

        public boolean enabled() {
            return enabled;
        }

        public NativeGrid grid() {
            return grid;
        }

        public List<DeformerForm> forms() {
            return forms;
        }

        public ExtendedMorphSet getExtendedKeyformMorphTargetSet() {
            return owner.extendedMorphSet;
        }

        public List<DeformerForm> getMorphTargetExtendedKeyforms() {
            return List.of();
        }

        public void setup(boolean reset, boolean ignored) {
            CURRENT_DEFORMER.cacheBuilds++;
            grid = new NativeGrid();
            grid.bindings.clear();
            for (var b : owner.axes) {
                var generated = new NativeBinding(b.guid.text());
                generated.keys.clear();
                for (int i = 0; i < b.keys.size() - 1; i++) {
                    generated.keys.add(b.keys.get(i));
                    if (b.type != NativeType.LINEAR)
                        for (int j = 1; j <= b.inserts; j++)
                            generated.keys.add(
                                    b.keys.get(i) + (b.keys.get(i + 1) - b.keys.get(i)) * j / (b.inserts + 1));
                }
                generated.keys.add(b.keys.get(b.keys.size() - 1));
                grid.bindings.add(generated);
            }
            for (float x : grid.bindings.get(0).keys)
                for (float y : grid.bindings.get(1).keys) {
                    int index = grid.allRows.size();
                    grid.allRows.add(new Row(
                            new AccessKey(List.of(
                                    new Coordinate(grid.bindings.get(0), x), new Coordinate(grid.bindings.get(1), y))),
                            new Guid(index < 9 ? "df0" : "dcached" + index)));
                }
            enabled = owner.axes.stream().anyMatch(b -> b.type != NativeType.LINEAR && b.inserts > 0);
            forms = new ArrayList<>();
            for (int i = 9; i < grid.allRows.size(); i++) forms.add(new DeformerForm("dcached" + i));
        }

        public boolean update(boolean force) {
            return true;
        }
    }

    record DeformerSaved(List<ParameterInterpolation> settings) {
        static DeformerSaved capture(DeformerFixture f) {
            return new DeformerSaved(f.source.axes.stream()
                    .map(b -> new ParameterInterpolation(
                            ParameterInterpolation.Method.valueOf(b.type.name()), b.inserts, b.scale))
                    .toList());
        }

        void restore(DeformerFixture f) {
            for (int i = 0; i < settings.size(); i++) {
                var s = settings.get(i);
                var b = f.source.axes.get(i);
                b.type = NativeType.valueOf(s.method().name());
                b.inserts = s.insertPointCount();
                b.scale = s.angleScale();
            }
        }
    }

    public static class DeformerUndo {
        final DeformerFixture f;
        final DeformerSaved before;
        DeformerSaved after;
        final List<Listener> listeners = new ArrayList<>();

        DeformerUndo(DeformerFixture f) {
            this.f = f;
            this.before = DeformerSaved.capture(f);
        }

        public boolean listen(Listener listener) {
            listeners.add(listener);
            return true;
        }

        public void undo() {
            if (after == null) after = DeformerSaved.capture(f);
            before.restore(f);
            listeners.forEach(l -> l.changed(this));
        }

        public void redo() {
            after.restore(f);
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static class DeformerStructuralUndo extends DeformerUndo {
        final DeformerSource source;
        final DeformerExtension extension;

        public DeformerStructuralUndo(DeformerSource source, DeformerExtension extension, int index, boolean add) {
            super(CURRENT_DEFORMER);
            this.source = source;
            this.extension = extension;
        }

        public DeformerStructuralUndo forceRedo() {
            redo();
            return this;
        }

        @Override
        public void undo() {
            source.extensions.remove(extension);
        }

        @Override
        public void redo() {
            source.extensions.add(extension);
        }
    }

    public static class DeformerCompositeUndo extends DeformerUndo {
        final List<DeformerUndo> children = new ArrayList<>();

        public DeformerCompositeUndo(String label) {
            super(CURRENT_DEFORMER);
        }

        public void add(DeformerUndo undo) {
            children.add(undo);
        }

        @Override
        public void undo() {
            for (int i = children.size() - 1; i >= 0; i--) children.get(i).undo();
            listeners.forEach(l -> l.changed(this));
        }

        @Override
        public void redo() {
            children.forEach(DeformerUndo::redo);
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static class DeformerEdit extends DeformerUndo {
        final List<DeformerUndo> undos = new ArrayList<>();

        DeformerEdit() {
            super(CURRENT_DEFORMER);
        }

        public boolean add(DeformerUndo undo, boolean significant) {
            if (!undos.isEmpty()) undos.get(undos.size() - 1).after = DeformerSaved.capture(CURRENT_DEFORMER);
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
            undos.forEach(DeformerUndo::redo);
            listeners.forEach(l -> l.changed(this));
        }
    }

    static DeformerFixture CURRENT_DEFORMER;

    public static class DeformerFixture implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {}

        final ParameterBindingTarget target;
        final DeformerSource source = new DeformerSource();
        final List<HistoryEntry> history = new ArrayList<>();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "deformer-interp-test", "document", 1, "model", 1, Thread.currentThread());
        final VerifiedMemberResolver resolver;
        final EditorAuthoringWriter writer;
        final EditorParameterInterpolationAccess access;
        DeformerEdit edit;
        int begins, modelUpdates, cacheBuilds, deformerPaletteRefreshes, partPaletteRefreshes;
        boolean current = true;

        DeformerFixture(ParameterBindingTarget target, String version, String missing) {
            this.target = target;
            CURRENT_DEFORMER = this;
            resolver = deformerResolver(version, missing);
            writer = new CoordinatorAuthoringWriter(coordinator, resolver, () -> binding);
            access = new EditorParameterInterpolationAccess(resolver, writer);
        }

        void writeBoth(ParameterInterpolation settings) {
            CURRENT_DEFORMER = this;
            access.writeMany(
                    source,
                    this,
                    target,
                    Map.of(source.axes.get(0).guid, settings, source.axes.get(1).guid, settings),
                    () -> {
                        if (!current) throw new IllegalStateException("stale");
                    },
                    coordinator,
                    binding);
        }

        void write(int axis, ParameterInterpolation s) {
            CURRENT_DEFORMER = this;
            access.write(
                    source,
                    this,
                    target,
                    source.axes.get(axis).guid,
                    s,
                    () -> {
                        if (!current) throw new IllegalStateException("stale");
                    },
                    coordinator,
                    binding);
        }

        ParameterInterpolation read(int axis) {
            return access.read(target, source, source.axes.get(axis).guid);
        }

        public static DeformerFixture instance() {
            return CURRENT_DEFORMER;
        }

        public DeformerFixture pack() {
            return this;
        }

        public void update() {
            modelUpdates++;
        }

        public void refresh(boolean immediate) {}

        public void refreshDeformerPalette(boolean immediate) {
            deformerPaletteRefreshes++;
        }

        public void refreshPartPalette(boolean immediate) {
            partPaletteRefreshes++;
        }

        public Object unexpected() {
            throw new AssertionError("unused selector");
        }

        public boolean isCurrent(EditorAuthoringTransactionCoordinator.Binding b) {
            return current && b.equals(binding);
        }

        public HistorySnapshot history(EditorAuthoringTransactionCoordinator.Binding b) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    history.size(),
                    history.size(),
                    List.copyOf(history),
                    !history.isEmpty(),
                    false,
                    "document",
                    "manager");
        }

        public Object beginEdit(EditorAuthoringTransactionCoordinator.Binding b, String label) {
            begins++;
            edit = new DeformerEdit();
            return edit;
        }

        public void endEdit(EditorAuthoringTransactionCoordinator.Binding b, Object edit, boolean abort) {
            if (abort) {
                this.edit.undo();
            } else {
                this.edit.undos.get(this.edit.undos.size() - 1).after = DeformerSaved.capture(this);
                history.add(new HistoryEntry(history.size(), "interpolation", true));
            }
        }

        public void refresh(EditorAuthoringTransactionCoordinator.Binding b, Set<EditorRefreshRequirement> r) {
            if (r.contains(EditorRefreshRequirement.MODEL_INSTANCES)) update();
            if (r.contains(EditorRefreshRequirement.DEFORMER_PALETTE)) deformerPaletteRefreshes++;
            if (r.contains(EditorRefreshRequirement.PART_PALETTE)) partPaletteRefreshes++;
        }

        public Optional<String> committedHistoryEntryId(
                EditorAuthoringTransactionCoordinator.Binding b,
                HistorySnapshot before,
                HistorySnapshot after,
                String id,
                String label) {
            return Optional.of("interpolation");
        }

        public String diagnosticId(String code, Throwable failure) {
            return code;
        }
    }

    static VerifiedMemberResolver deformerResolver(String version, String missing) {
        Map<String, StaticSelector> aliases = new LinkedHashMap<>();
        for (var s : selectors()) aliases.put(s.alias(), s);
        for (String alias : EditorParameterInterpolationSelectorContract.REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, DeformerFixture.class, "unexpected"));
        for (String alias : EditorParameterBindingWriteSelectorContract.REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, DeformerFixture.class, "unexpected"));
        for (String alias : EditorParameterInterpolationSelectorContract.MORPH_CACHE_ALIASES)
            aliases.putIfAbsent(alias, method(alias, DeformerFixture.class, "unexpected"));
        for (String alias : EditorParameterInterpolationSelectorContract.WARP_REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, DeformerFixture.class, "unexpected"));
        for (String alias : EditorParameterInterpolationSelectorContract.ROTATION_REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, DeformerFixture.class, "unexpected"));

        aliases.put(
                M + "keyform-binding.legacy-type",
                method(M + "keyform-binding.legacy-type", NativeBinding.class, "legacy"));
        aliases.put(
                M + "keyform-binding.illegal-extended",
                method(M + "keyform-binding.illegal-extended", NativeBinding.class, "illegal"));
        for (String[] spec :
                List.of(new String[] {"extended-type", "type"}, new String[] {"insert-count", "inserts"}, new String[] {
                    "extended-scale", "scale"
                })) {
            aliases.put(
                    M + "keyform-binding." + spec[0],
                    method(M + "keyform-binding." + spec[0], NativeBinding.class, spec[1]));
            Class<?> arg =
                    spec[1].equals("type") ? NativeType.class : spec[1].equals("inserts") ? int.class : float.class;
            aliases.put(
                    M + "keyform-binding.set-" + spec[0],
                    method(M + "keyform-binding.set-" + spec[0], NativeBinding.class, spec[1], arg));
        }
        for (String[] spec :
                List.of(new String[] {"linear", "LINEAR"}, new String[] {"ellipse", "ELLIPSE"}, new String[] {
                    "sns-curve", "SNS_CURVE"
                }))
            aliases.put(
                    M + "extended-type." + spec[0],
                    StaticSelector.field(
                            M + "extended-type." + spec[0],
                            Fields.class.getName().replace('.', '/'),
                            spec[1],
                            "L" + NativeType.class.getName().replace('.', '/') + ";",
                            25));
        aliases.put(
                M + "extended-interpolation.class",
                StaticSelector.classSelector(
                        M + "extended-interpolation.class",
                        DeformerExtension.class.getName().replace('.', '/')));
        aliases.put(
                M + "group-undo.create",
                StaticSelector.constructor(
                        M + "group-undo.create",
                        DeformerCompositeUndo.class.getName().replace('.', '/'),
                        "(Ljava/lang/String;)V",
                        1));
        aliases.put(
                "cubism.texture-atlas.group-undo.add",
                method("cubism.texture-atlas.group-undo.add", DeformerCompositeUndo.class, "add", DeformerUndo.class));
        aliases.put(
                "cubism.texture-atlas.undo.force-redo",
                method("cubism.texture-atlas.undo.force-redo", DeformerStructuralUndo.class, "forceRedo"));
        aliases.put(
                M + "undo-add-remove-extension.create",
                StaticSelector.constructor(
                        M + "undo-add-remove-extension.create",
                        DeformerStructuralUndo.class.getName().replace('.', '/'),
                        "(L" + DeformerSource.class.getName().replace('.', '/') + ";L"
                                + DeformerExtension.class.getName().replace('.', '/') + ";IZ)V",
                        1));
        aliases.put(
                M + "extended-interpolation.create",
                StaticSelector.constructor(
                        M + "extended-interpolation.create",
                        DeformerExtension.class.getName().replace('.', '/'),
                        "(L" + DeformerSource.class.getName().replace('.', '/') + ";)V",
                        1));
        for (String[] spec : List.of(
                new String[] {"owner", "owner"},
                new String[] {"enabled", "enabled"},
                new String[] {"grid", "grid"},
                new String[] {"forms", "forms"},
                new String[] {"morph-set", "getExtendedKeyformMorphTargetSet"},
                new String[] {"morph-forms", "getMorphTargetExtendedKeyforms"}))
            aliases.put(
                    M + "extended-interpolation." + spec[0],
                    method(M + "extended-interpolation." + spec[0], DeformerExtension.class, spec[1]));
        aliases.put(
                M + "extended-morph-set.class",
                StaticSelector.classSelector(
                        M + "extended-morph-set.class",
                        ExtendedMorphSet.class.getName().replace('.', '/')));
        aliases.put(
                M + "extended-morph-setting.class",
                StaticSelector.classSelector(
                        M + "extended-morph-setting.class",
                        ExtendedMorphSetting.class.getName().replace('.', '/')));
        for (var s : List.of(
                method(M + "extended-morph-set.enabled", ExtendedMorphSet.class, "isExtendedInterpolationEnabled"),
                method(M + "extended-morph-set.needs-setup", ExtendedMorphSet.class, "isNeedSetupFormStructure"),
                method(M + "extended-morph-set.contains-illegal", ExtendedMorphSet.class, "containsIllegalSetting"),
                method(M + "extended-morph-set.setting", ExtendedMorphSet.class, "getSetting", Guid.class),
                method(
                        M + "extended-morph-set.set-setting",
                        ExtendedMorphSet.class,
                        "setSetting",
                        Guid.class,
                        NativeType.class,
                        int.class,
                        float.class),
                method(M + "extended-morph-set.remove-setting", ExtendedMorphSet.class, "removeSetting", Guid.class),
                method(M + "extended-morph-set.extended-keys", ExtendedMorphSet.class, "getExtendedKeys", Guid.class),
                method(M + "extended-morph-set.bake", ExtendedMorphSet.class, "bake", Targets.class),
                method(M + "extended-morph-setting.type", ExtendedMorphSetting.class, "type"),
                method(M + "extended-morph-setting.insert-count", ExtendedMorphSetting.class, "inserts"),
                method(M + "extended-morph-setting.scale", ExtendedMorphSetting.class, "scale"),
                method(M + "extended-morph-setting.illegal", ExtendedMorphSetting.class, "illegal")))
            aliases.put(s.alias(), s);

        for (var s : List.of(
                method(
                        M + "extended-interpolation.setup-forms",
                        DeformerExtension.class,
                        "setup",
                        boolean.class,
                        boolean.class),
                method(M + "extended-interpolation.update-forms", DeformerExtension.class, "update", boolean.class),
                method(M + "deformer-source.guid", DeformerSource.class, "guid"),
                method(M + "warp-source.row", DeformerSource.class, "rows"),
                method(M + "warp-source.col", DeformerSource.class, "cols"),
                method(M + "warp-source.quad-transform", DeformerSource.class, "quad"),
                method(M + "warp-source.keyforms", DeformerSource.class, "forms"),
                method(M + "rotation-source.base-angle", DeformerSource.class, "baseAngle"),
                method(M + "rotation-source.keyforms", DeformerSource.class, "forms"),
                method(M + "parameter-controllable.keyform-grid", DeformerSource.class, "grid"),
                method(M + "parameter-controllable.morph-target-set", DeformerSource.class, "morphs"),
                method(M + "parameter-controllable-source.extensions", DeformerSource.class, "extensions"),
                method(
                        M + "parameter-controllable-source.extended-morph-set",
                        DeformerSource.class,
                        "extendedMorphSet"),
                method(M + "parameter-controllable-source.handler", DeformerSource.class, "handler"),
                method(
                        M + "parameter-controllable-handler.create-undo-for-all-edit",
                        DeformerSource.class,
                        "snapshot",
                        String.class),
                method(M + "parameter-source.guid", Binding.class, "guid"),
                method("cubism.editor-history.semantic.form.guid", DeformerForm.class, "guid"),
                method(M + "warp-form.positions", DeformerForm.class, "positions"),
                method(M + "rotation-form.angle", DeformerForm.class, "angle"),
                method(M + "rotation-form.origin-x", DeformerForm.class, "originX"),
                method(M + "rotation-form.origin-y", DeformerForm.class, "originY"),
                method(M + "rotation-form.scale", DeformerForm.class, "scale"),
                method(M + "rotation-form.reflect-x", DeformerForm.class, "reflectX"),
                method(M + "rotation-form.reflect-y", DeformerForm.class, "reflectY"),
                method(M + "deformer-form.opacity", DeformerForm.class, "opacity"),
                method(M + "keyform-grid.find-binding", NativeGrid.class, "find", Guid.class),
                method(M + "keyform-grid.rows", NativeGrid.class, "rows"),
                method(M + "keyform-grid-row.guid", Row.class, "formGuid"),
                method(M + "undo.add", DeformerEdit.class, "add", DeformerUndo.class, boolean.class),
                method(M + "undo.add-listener", DeformerUndo.class, "listen", Listener.class),
                method(M + "undo.execute-undo", DeformerUndo.class, "undo"),
                method(M + "model-source.update-instances", DeformerFixture.class, "update"),
                method(M + "app-controller.complete-pack", DeformerFixture.class, "pack"),
                method(M + "complete-pack.update-parameter", DeformerFixture.class, "refresh", boolean.class),
                method(
                        M + "complete-pack.update-deformer-palette",
                        DeformerFixture.class,
                        "refreshDeformerPalette",
                        boolean.class),
                method(
                        M + "complete-pack.update-part-palette",
                        DeformerFixture.class,
                        "refreshPartPalette",
                        boolean.class),
                method(M + "complete-pack.repaint-canvas", DeformerFixture.class, "refresh", boolean.class)))
            aliases.put(s.alias(), s);

        aliases.put(
                M + "app-controller.instance",
                StaticSelector.staticMethod(
                        M + "app-controller.instance",
                        DeformerFixture.class.getName().replace('.', '/'),
                        "instance",
                        "()L" + DeformerFixture.class.getName().replace('.', '/') + ";",
                        9));
        aliases.put(
                M + "undo-listener.class",
                StaticSelector.classSelector(
                        M + "undo-listener.class", Listener.class.getName().replace('.', '/')));

        var caps = new HashSet<String>();
        caps.addAll(EditorWarpAuthoringSelectorContract.CAPABILITY_IDS);
        caps.addAll(EditorRotationAuthoringSelectorContract.CAPABILITY_IDS);
        caps.add("cubism.editor-model.read");
        caps.add(EditorParameterInterpolationSelectorContract.READ_CAPABILITY_ID);
        caps.add(EditorParameterInterpolationSelectorContract.CAPABILITY_ID);
        caps.add(EditorParameterBindingWriteSelectorContract.WARP_CAPABILITY_ID);
        caps.add(EditorParameterBindingWriteSelectorContract.ROTATION_CAPABILITY_ID);
        caps.add(EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID);
        return TestVerifiedResolvers.create(
                version,
                EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                caps,
                aliases.values().stream()
                        .filter(s -> !s.alias().equals(missing))
                        .toList(),
                DeformerFixture.class.getClassLoader());
    }
}
