package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorArtMeshAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorRotationAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorWarpAuthoringReadAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterBindingAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterBindingVetoedException;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.warp.EditorRotationKeyformAccessTest;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.*;
import dev.turboism.mapping.verification.selector.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.modeling.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Real binding adapter, snapshot decoder and coordinator; only native members are substitutes. */
class EditorParameterBindingTransactionTest {
    @ParameterizedTest
    @ValueSource(strings = {"mesh", "warp", "rotation"})
    void valueBasedBindingUsesNativeIdentitiesAndPreservesTransactionRecovery(String kind) {
        EditorHostThread.dispatch("Value-based binding", () -> {
            for (boolean abort : List.of(false, true)) {
                var f = new Fixture("", kind.equals("warp"), kind.equals("rotation"));
                java.util.function.Supplier<Object> read = () -> switch (kind) {
                    case "warp" -> f.warpRead();
                    case "rotation" -> f.rotationRead();
                    default -> f.read();
                };
                var before = read.get();
                var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Bind values"), () -> {
                    f.access.bindValues(f.target, List.of(1f, -1f, 0f));
                    if (abort) throw new IllegalStateException("after binding");
                    return null;
                });
                assertEquals(
                        abort ? AuthoringTransactionOutcome.ROLLED_BACK : AuthoringTransactionOutcome.COMMITTED,
                        result.outcome());
                if (abort) {
                    assertEquals(before, read.get());
                    assertTrue(f.history.isEmpty());
                } else {
                    assertEquals(List.of(-1f, 0f, 1f), f.grid.bindings().get(0).keys);
                    var after = read.get();
                    assertThrows(
                            IllegalStateException.class, () -> f.access.bindValues(f.target, List.of(-1f, 0f, 1f)));
                    assertEquals(after, read.get());
                    f.edit.undo();
                    assertEquals(before, read.get());
                    f.edit.redo();
                    assertEquals(after, read.get());
                }
                assertEquals(1, f.begins);
            }
            return null;
        });
    }

    @Test
    void bindingWritesEmitFourPhaseLifecycleHonorVetoAndSkipNoOps() {
        EditorHostThread.dispatch("Binding lifecycle and veto", () -> {
            var broker = RuntimeEventBroker.synchronousOnly();
            var lifecycleEvents = new ParameterBindingLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            var owner = broker.admit("param.binding.lifecycle.test");
            var shouldVeto = new AtomicBoolean(false);
            var phases = new ArrayList<String>();
            broker.subscribe(owner.key(), ParameterBindingLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto:" + event.operation() + ":"
                        + event.parameterIds().stream().map(ParameterId::value).toList() + ":"
                        + event.targets().size() + ":"
                        + event.pointId().map(ParameterBindingPointId::value).orElse(""));
                if (shouldVeto.get()) {
                    event.cancel("blocked binding");
                }
            });
            broker.subscribe(
                    owner.key(),
                    ParameterBindingLifecycleEvent.Before.class,
                    event -> phases.add("Before:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterBindingLifecycleEvent.On.class,
                    event -> phases.add("On:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterBindingLifecycleEvent.After.class,
                    event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            var f = new Fixture("", false, false, lifecycleEvents);
            var semanticEntered = new AtomicBoolean(false);

            // 1. Vetoed bind blocks cleanly with zero edits and zero deferred semantic entry
            shouldVeto.set(true);
            assertThrows(
                    ParameterBindingVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> {
                                semanticEntered.set(true);
                                admitted.getAsBoolean();
                            },
                            () -> {
                                f.access.bind(f.target, points(-1f, 0f, 1f));
                                return null;
                            }));
            assertEquals(List.of("BeforeVeto:BIND:[same-id]:1:"), phases);
            assertEquals(0, f.begins);
            assertFalse(semanticEntered.get());

            // 2. Admitted BIND
            shouldVeto.set(false);
            phases.clear();
            f.access.bind(f.target, points(-1f, 0f, 1f));
            assertEquals(List.of("BeforeVeto:BIND:[same-id]:1:", "Before:BIND", "On:BIND", "After:BIND:true"), phases);

            // 3. Admitted CREATE_POINT
            phases.clear();
            var createdPoint = points(0.5f).get(0);
            f.access.createPoint(f.target, createdPoint);
            assertEquals(
                    List.of(
                            "BeforeVeto:CREATE_POINT:[same-id]:1:"
                                    + createdPoint.id().value(),
                            "Before:CREATE_POINT",
                            "On:CREATE_POINT",
                            "After:CREATE_POINT:true"),
                    phases);

            // 4. MOVE_POINT (admit + no-op same value short-circuit)
            phases.clear();
            var movedPointId = createdPoint.id();
            f.access.movePoint(f.target, movedPointId, 0.25f);
            assertEquals(
                    List.of(
                            "BeforeVeto:MOVE_POINT:[same-id]:1:" + movedPointId.value(),
                            "Before:MOVE_POINT",
                            "On:MOVE_POINT",
                            "After:MOVE_POINT:true"),
                    phases);
            phases.clear();
            var movedNowId = new ParameterBindingPointId("p0.25");
            f.access.movePoint(f.target, movedNowId, 0.25f);
            assertEquals(List.of(), phases);

            // 5. Admitted DELETE_POINT
            phases.clear();
            f.access.deletePoint(f.target, movedNowId);
            assertEquals(
                    List.of(
                            "BeforeVeto:DELETE_POINT:[same-id]:1:" + movedNowId.value(),
                            "Before:DELETE_POINT",
                            "On:DELETE_POINT",
                            "After:DELETE_POINT:true"),
                    phases);

            // 6. Vetoed UNBIND blocks cleanly
            int beginsBeforeUnbindVeto = f.begins;
            shouldVeto.set(true);
            phases.clear();
            assertThrows(
                    ParameterBindingVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> {
                                semanticEntered.set(true);
                                admitted.getAsBoolean();
                            },
                            () -> {
                                f.access.unbind(f.target);
                                return null;
                            }));
            assertEquals(List.of("BeforeVeto:UNBIND:[same-id]:1:"), phases);
            assertEquals(beginsBeforeUnbindVeto, f.begins);
            assertFalse(semanticEntered.get());

            // 7. Admitted UNBIND + no-op UNBIND when already absent
            shouldVeto.set(false);
            phases.clear();
            f.access.unbind(f.target);
            assertEquals(
                    List.of("BeforeVeto:UNBIND:[same-id]:1:", "Before:UNBIND", "On:UNBIND", "After:UNBIND:true"),
                    phases);
            phases.clear();
            f.access.unbind(f.target);
            assertEquals(List.of(), phases);

            // 8. Vetoed & admitted BIND_VALUES
            int beginsBeforeBindValuesVeto = f.begins;
            shouldVeto.set(true);
            phases.clear();
            assertThrows(
                    ParameterBindingVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> {
                                semanticEntered.set(true);
                                admitted.getAsBoolean();
                            },
                            () -> {
                                f.access.bindValues(f.target, List.of(-1f, 0f, 1f));
                                return null;
                            }));
            assertEquals(List.of("BeforeVeto:BIND_VALUES:[same-id]:1:"), phases);
            assertEquals(beginsBeforeBindValuesVeto, f.begins);
            assertFalse(semanticEntered.get());

            shouldVeto.set(false);
            phases.clear();
            f.access.bindValues(f.target, List.of(-1f, 0f, 1f));
            assertEquals(
                    List.of(
                            "BeforeVeto:BIND_VALUES:[same-id]:1:",
                            "Before:BIND_VALUES",
                            "On:BIND_VALUES",
                            "After:BIND_VALUES:true"),
                    phases);
            return null;
        });
    }

    @Test
    void invalidBindingValuesRejectBeforeNativeMutation() {
        EditorHostThread.dispatch("Invalid binding values", () -> {
            var f = new Fixture();
            var before = f.read();
            assertThrows(NullPointerException.class, () -> f.access.bindValues(f.target, null));
            assertThrows(NullPointerException.class, () -> f.access.bindValues(f.target, Arrays.asList(0f, null)));
            assertThrows(IllegalArgumentException.class, () -> f.access.bindValues(f.target, List.of()));
            for (float value : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY})
                assertThrows(IllegalArgumentException.class, () -> f.access.bindValues(f.target, List.of(value)));
            for (float value : new float[] {0f, .0000001f})
                assertThrows(IllegalStateException.class, () -> f.access.bindValues(f.target, List.of(0f, value)));
            assertEquals(before, f.read());
            assertEquals(0, f.begins);
            return null;
        });
    }

    @Test
    void parameterBindingHistoryUsesStaticPropertyObjectContextAndValueTokens() {
        EditorHostThread.dispatch("Parameter binding history tokens", () -> {
            final var vocabulary = HistoryVocabulary.standard();
            final var f = new Fixture();
            final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Bind values"), () -> {
                f.access.bindValues(f.target, List.of(-1f, 0f, 1f));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(1, f.recordedHistoryDetails.size());
            final var change = f.recordedHistoryDetails.get(0).changes().get(0);
            assertEquals(Optional.of("parameterBinding"), change.property());
            assertTrue(vocabulary.properties().containsKey("parameterBinding"));
            assertEquals(HistoryEditContext.Kind.OBJECT, change.context().kind());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", "same-id", "[]")),
                    change.before());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken(
                            "PARAMETER_BINDING_KEYS", "same-id", "[-1.0, 0.0, 1.0]")),
                    change.after());

            final var fLong = new Fixture();
            final var longKeys = new ArrayList<Float>();
            for (int i = 0; i < 60; i++) {
                longKeys.add((float) i);
            }
            final var longResult =
                    fLong.coordinator.execute(fLong.binding, AuthoringTransactionOptions.of("Bind many"), () -> {
                        fLong.access.bindValues(fLong.target, longKeys);
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, longResult.outcome());
            assertEquals(1, fLong.recordedHistoryDetails.size());
            final var longChange = fLong.recordedHistoryDetails.get(0).changes().get(0);
            assertEquals(Optional.of("parameterBinding"), longChange.property());
            final String expectedSummary =
                    HistoryVocabulary.encodeValueToken("PARAMETER_KEYS_SUMMARY", "60", "0.0", "59.0");
            assertEquals(
                    Optional.of(
                            HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", "same-id", expectedSummary)),
                    longChange.after());
            return null;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"mesh", "warp", "rotation"})
    void valueBasedPartialNativeInsertionRollsBack(String kind) {
        EditorHostThread.dispatch("Partial value-based binding", () -> {
            var f = new Fixture("", kind.equals("warp"), kind.equals("rotation"));
            java.util.function.Supplier<Object> read = () -> switch (kind) {
                case "warp" -> f.warpRead();
                case "rotation" -> f.rotationRead();
                default -> f.read();
            };
            var before = read.get();
            f.grid.failAt = 2;
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Partial bind"), () -> {
                f.access.bindValues(f.target, List.of(-1f, 0f, 1f));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals(before, read.get());
            assertTrue(f.history.isEmpty());
            return null;
        });
    }

    @Test
    void composedBindingHistoryRefreshesOnceAfterAllChildRestores() {
        EditorHostThread.dispatch("Binding history refresh", () -> {
            var f = new Fixture();
            var before = f.read();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("composed bind"), () -> {
                f.access.bind(f.target, points(-1, 0, 1));
                f.access.createPoint(f.target, points(.5f).get(0));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            var after = f.read();
            f.modelUpdates = 0;
            f.afterNextUpdate = () -> assertEquals(before, f.read(), "refresh must see every child restored");
            f.edit.undo();
            assertEquals(before, f.read());
            assertEquals(1, f.modelUpdates);
            f.modelUpdates = 0;
            f.afterNextUpdate = () -> assertEquals(after, f.read(), "refresh must see every child reapplied");
            f.edit.redo();
            assertEquals(after, f.read());
            assertEquals(1, f.modelUpdates);
            return null;
        });
    }

    @Test
    void rotationBindingsJoinOneRootWithUndoRedoAndAbortRecovery() {
        EditorHostThread.dispatch("Rotation binding root", () -> {
            for (boolean abort : List.of(false, true))
                for (boolean nativeAbort : List.of(false, true)) {
                    var f = new Fixture("", false, true);
                    f.nativeAbort = nativeAbort;
                    var before = f.rotationRead();
                    var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Roll bind"), () -> {
                        f.access.bind(f.target, points(-1, 0, 1));
                        f.access.createPoint(f.target, points(.5f).get(0));
                        if (abort) throw new IllegalStateException("after Rotation bind");
                        return null;
                    });
                    assertEquals(
                            abort ? AuthoringTransactionOutcome.ROLLED_BACK : AuthoringTransactionOutcome.COMMITTED,
                            result.outcome());
                    assertEquals(1, f.begins);
                    if (abort) {
                        assertEquals(before, f.rotationRead());
                        assertTrue(f.history.isEmpty());
                    } else {
                        assertEquals(
                                List.of(-1f, 0f, .5f, 1f),
                                f.rotationRead().axes().get(0).keys());
                        var after = f.rotationRead();
                        f.edit.undo();
                        assertEquals(before, f.rotationRead());
                        f.edit.redo();
                        assertEquals(after, f.rotationRead());
                    }
                }
            return null;
        });
    }

    @Test
    void rotationPartialBindingAndProtectedBaseAngleChangeRestoreCompleteSnapshot() {
        EditorHostThread.dispatch("Rotation binding failure", () -> {
            for (boolean nativeAbort : List.of(false, true))
                for (boolean partial : List.of(false, true)) {
                    var f = new Fixture("", false, true);
                    f.nativeAbort = nativeAbort;
                    var before = f.rotationRead();
                    if (partial) f.grid.failAt = 2;
                    else f.afterNextUpdate = () -> f.source.baseAngle = 15;
                    var result =
                            f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("failed Roll bind"), () -> {
                                f.access.bind(f.target, points(-1, 0, 1));
                                return null;
                            });
                    assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                    assertEquals(before, f.rotationRead());
                }
            return null;
        });
    }

    static final String M = "cubism.editor-model.";
    static final ArtMeshId ID = new ArtMeshId("Mesh");
    static final ParameterId PARAM = new ParameterId("same-id");
    static final ParameterBindingTarget TARGET = ParameterBindingTarget.artMesh(ID);

    static List<ParameterBindingPoint> points(float... values) {
        var result = new ArrayList<ParameterBindingPoint>();
        for (float value : values)
            result.add(new ParameterBindingPoint(new ParameterBindingPointId("p" + value), value));
        return result;
    }

    @Test
    void warpBindingsJoinOneRootWithCompleteUndoRedoAndAbortRecovery() {
        EditorHostThread.dispatch("Warp binding root", () -> {
            for (boolean abort : List.of(false, true))
                for (boolean nativeAbort : List.of(false, true)) {
                    var f = new Fixture("", true);
                    f.nativeAbort = nativeAbort;
                    var before = f.warpRead();
                    var result = f.coordinator.execute(
                            f.binding, AuthoringTransactionOptions.of("Warp bind and densify"), () -> {
                                f.access.bind(f.target, points(-1, 0, 1));
                                f.access.createPoint(f.target, points(.5f).get(0));
                                if (abort) throw new IllegalStateException("after Warp bind");
                                return null;
                            });
                    assertEquals(
                            abort ? AuthoringTransactionOutcome.ROLLED_BACK : AuthoringTransactionOutcome.COMMITTED,
                            result.outcome());
                    assertEquals(1, f.begins);
                    if (abort) {
                        assertEquals(before, f.warpRead());
                        assertTrue(f.history.isEmpty());
                    } else {
                        assertEquals(
                                List.of(-1f, 0f, .5f, 1f),
                                f.warpRead().axes().get(0).keys());
                        var after = f.warpRead();
                        f.edit.undo();
                        assertEquals(before, f.warpRead());
                        f.edit.redo();
                        assertEquals(after, f.warpRead());
                    }
                }
            return null;
        });
    }

    @Test
    void warpBindingPartialMutationAndMissingRecoverySelectorDoNotCommit() {
        EditorHostThread.dispatch("Warp binding failure", () -> {
            for (boolean nativeAbort : List.of(false, true)) {
                var f = new Fixture("", true);
                f.nativeAbort = nativeAbort;
                f.grid.failAt = 2;
                var before = f.warpRead();
                var result =
                        f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("partial Warp bind"), () -> {
                            f.access.bind(f.target, points(-1, 0, 1));
                            return null;
                        });
                assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                assertEquals(before, f.warpRead());
            }
            var f = new Fixture(M + "undo.execute-undo", true);
            var before = f.warpRead();
            var result =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("missing Warp recovery"), () -> {
                        f.access.bind(f.target, points(-1, 0, 1));
                        return null;
                    });
            assertNotEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(0, f.begins);
            assertEquals(before, f.warpRead());
            return null;
        });
    }

    @Test
    void warpGridCollateralChangeRejectsAndNativeUndoRestoresDimensions() {
        EditorHostThread.dispatch("Warp binding protected dimensions", () -> {
            for (boolean nativeAbort : List.of(false, true)) {
                var f = new Fixture("", true);
                f.nativeAbort = nativeAbort;
                var before = f.warpRead();
                f.afterNextUpdate = () -> f.source.rows = 2;
                var result =
                        f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("bad Warp dimensions"), () -> {
                            f.access.bind(f.target, points(-1, 0, 1));
                            return null;
                        });
                assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                assertEquals(before, f.warpRead());
            }
            return null;
        });
    }

    @Test
    void warpBindingRecoveryNeverTouchesAReplacementSource() {
        EditorHostThread.dispatch("Warp binding source replacement", () -> {
            var f = new Fixture("", true);
            f.nativeAbort = false;
            var replacement = new NativeSource();
            var foreignBefore = new EditorArtMeshAuthoringReadAccess(f.resolver).read(ID, replacement);
            f.afterNextUpdate = () -> f.lookupSource = replacement;
            var result =
                    f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("replaced Warp source"), () -> {
                        f.access.bind(f.target, points(-1, 0, 1));
                        return null;
                    });
            assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
            assertEquals(foreignBefore, new EditorArtMeshAuthoringReadAccess(f.resolver).read(ID, replacement));
            assertFalse(f.source.grid.bindings().isEmpty()); // Unsafe compensation was not attempted.
            return null;
        });
    }

    @Test
    void createdWarpBindingRecoverySkipsASourceAlreadyRemovedByNativeAbort() {
        EditorHostThread.dispatch("created Warp binding recovery", () -> {
            for (boolean nativeAbort : List.of(false, true)) {
                var f = new Fixture("", true);
                f.present = false;
                f.nativeAbort = nativeAbort;
                var result =
                        f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("create and bind Warp"), () -> {
                            f.coordinator.mutateCreated(
                                    f.binding,
                                    f.source,
                                    new EditorUndoContribution(
                                            "cubism.warp-deformer.create",
                                            "model:warp:Warp",
                                            "create Warp",
                                            (edit, label) -> assertTrue(((Edit) edit).add(new Undo(f), true)),
                                            () -> f.present = true,
                                            () -> f.present,
                                            () -> f.present = false,
                                            () -> !f.present,
                                            Set.of()));
                            f.access.bind(f.target, points(-1, 0, 1));
                            throw new IllegalStateException("later failure");
                        });
                assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                assertFalse(f.present);
                assertTrue(f.history.isEmpty());
            }
            return null;
        });
    }

    @Test
    void bindAndDensifyShareRootAndNativeUndoRedo() {
        EditorHostThread.dispatch("binding transaction", () -> {
            var f = new Fixture();
            var before = f.read();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("dense binding"), () -> {
                f.access.bind(TARGET, points(-1, 0, 1));
                f.access.createPoint(TARGET, points(.5F).get(0));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(1, f.begins);
            assertEquals(1, f.history.size());
            assertEquals(List.of(-1F, 0F, .5F, 1F), f.read().axes().get(0).keys());
            var after = f.read();
            f.edit.undo();
            assertEquals(before, f.read());
            f.edit.redo();
            assertEquals(after, f.read());
            return null;
        });
    }

    @Test
    void failedBindingAndDensificationRestoreCompleteSnapshot() {
        EditorHostThread.dispatch("binding recovery", () -> {
            for (boolean nativeAbort : List.of(false, true))
                for (int failAt : List.of(0, 1, 2, 3)) {
                    var f = new Fixture();
                    f.nativeAbort = nativeAbort;
                    var before = f.read();
                    f.rejectAt = failAt < 3 ? failAt : 0;
                    f.grid.failAt = failAt == 3 ? 2 : 0;
                    var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("failure"), () -> {
                        f.access.bind(TARGET, points(-1, 0, 1));
                        f.access.createPoint(TARGET, points(.5F).get(0));
                        throw new IllegalStateException("after binding");
                    });
                    assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome(), nativeAbort + ":" + failAt);
                    assertEquals(before, f.read());
                    assertEquals(0, f.history.size());
                    assertEquals(1, f.begins);
                }
            return null;
        });
    }

    @Test
    void denseRotationKeysDoNotOverflowHistoryBeforeOrAfterValues() {
        EditorHostThread.dispatch("dense rotation binding", () -> {
            var f = new Fixture();
            var before = f.read();
            var dense = new float[45];
            for (int i = 0; i < dense.length; i++) dense[i] = -1F + 2F * i / 44F;
            assertTrue(points(dense).stream()
                            .map(ParameterBindingPoint::value)
                            .toList()
                            .toString()
                            .length()
                    > 256);
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("dense rotation"), () -> {
                f.access.bind(TARGET, points(dense));
                f.access.createPoint(TARGET, points(.123F).get(0));
                return null;
            });
            assertEquals(
                    AuthoringTransactionOutcome.COMMITTED,
                    result.outcome(),
                    result.diagnosticId().orElse(""));
            assertEquals(46, f.read().axes().get(0).keys().size());
            var after = f.read();
            f.edit.undo();
            assertEquals(before, f.read());
            f.edit.redo();
            assertEquals(after, f.read());
            return null;
        });
    }

    @Test
    void moveDeleteAndUnbindJoinTheSameRoot() {
        EditorHostThread.dispatch("binding edits", () -> {
            var f = new Fixture();
            var before = f.read();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("edit binding"), () -> {
                f.access.bind(TARGET, points(-1, 0, 1));
                f.access.movePoint(TARGET, new ParameterBindingPointId("p0.0"), .25F);
                assertEquals(List.of(-1F, .25F, 1F), f.read().axes().get(0).keys());
                f.access.deletePoint(TARGET, new ParameterBindingPointId("p0.25"));
                assertEquals(List.of(-1F, 1F), f.read().axes().get(0).keys());
                f.access.unbind(TARGET);
                assertEquals(before, f.read());
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
            assertEquals(1, f.begins);
            assertEquals(4, f.edit.undos.size());
            f.edit.undo();
            assertEquals(before, f.read());
            return null;
        });
    }

    @Test
    void movePointAcrossExistingKeyPreservesKeyformShapesThroughUndoAndRedo() {
        EditorHostThread.dispatch("cross-key movePoint", () -> {
            var f = new Fixture();
            var bindResult = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("bind"), () -> {
                f.access.bind(TARGET, points(-1f, 0f, 0.5f));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, bindResult.outcome());
            assertEquals("shape@-1.0", f.grid.keyShapes.get(-1f));
            assertEquals("shape@0.0", f.grid.keyShapes.get(0f));
            assertEquals("shape@0.5", f.grid.keyShapes.get(0.5f));

            var moveForward = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("move forward"), () -> {
                f.access.movePoint(TARGET, new ParameterBindingPointId("p0.0"), 1f);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, moveForward.outcome());
            assertEquals(List.of(-1f, 0.5f, 1f), f.read().axes().get(0).keys());
            assertEquals("shape@-1.0", f.grid.keyShapes.get(-1f));
            assertEquals("shape@0.5", f.grid.keyShapes.get(0.5f));
            assertEquals("shape@0.0", f.grid.keyShapes.get(1f));

            f.edit.undo();
            assertEquals(List.of(-1f, 0f, 0.5f), f.read().axes().get(0).keys());
            assertEquals("shape@-1.0", f.grid.keyShapes.get(-1f));
            assertEquals("shape@0.0", f.grid.keyShapes.get(0f));
            assertEquals("shape@0.5", f.grid.keyShapes.get(0.5f));

            f.edit.redo();
            assertEquals(List.of(-1f, 0.5f, 1f), f.read().axes().get(0).keys());
            assertEquals("shape@0.0", f.grid.keyShapes.get(1f));

            var moveReverse = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("move reverse"), () -> {
                f.access.movePoint(TARGET, new ParameterBindingPointId("p1.0"), -0.5f);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, moveReverse.outcome());
            assertEquals(List.of(-1f, -0.5f, 0.5f), f.read().axes().get(0).keys());
            assertEquals("shape@-1.0", f.grid.keyShapes.get(-1f));
            assertEquals("shape@0.0", f.grid.keyShapes.get(-0.5f));
            assertEquals("shape@0.5", f.grid.keyShapes.get(0.5f));
            return null;
        });
    }

    @Test
    void bindingMutationsSyncExtendedInterpolationAcrossCommitRollbackAndUndoRedo() {
        EditorHostThread.dispatch("extended interpolation sync", () -> {
            var f = new Fixture();
            var ext = new FakeExtendedInterpolationExt();
            f.source.extensions.add(ext);

            var committed = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("bind with ext"), () -> {
                f.access.bind(TARGET, points(-1f, 0f, 1f));
                f.access.movePoint(TARGET, new ParameterBindingPointId("p0.0"), 0.25f);
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.COMMITTED, committed.outcome());
            assertTrue(ext.setupCalls >= 2, "extended interpolation must rebuild after each binding mutation");
            assertTrue(ext.updateCalls >= 2);
            assertTrue(
                    f.edit.undos.stream().anyMatch(ExtUndo.class::isInstance),
                    "extended interpolation Undo entry must be recorded into the root edit");

            int setupsBeforeUndo = ext.setupCalls;
            f.edit.undo();
            assertTrue(ext.setupCalls > setupsBeforeUndo, "Undo replay must rebuild extended interpolation");

            int setupsBeforeRedo = ext.setupCalls;
            f.edit.redo();
            assertTrue(ext.setupCalls > setupsBeforeRedo, "Redo replay must rebuild extended interpolation");

            // Compensation path (nativeAbort=false forces compensating restore):
            var fComp = new Fixture();
            var extComp = new FakeExtendedInterpolationExt();
            fComp.source.extensions.add(extComp);
            fComp.nativeAbort = false;
            var rolledBack = fComp.coordinator.execute(fComp.binding, AuthoringTransactionOptions.of("abort"), () -> {
                fComp.access.bind(TARGET, points(-1f, 0f, 1f));
                throw new IllegalStateException("force compensation");
            });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, rolledBack.outcome());
            assertTrue(extComp.setupCalls >= 2, "compensation must also rebuild extended interpolation");
            assertTrue(extComp.updateCalls >= 2);
            return null;
        });
    }

    @Test
    void rejectsListenerAndIncorrectNativeKeysWithoutFalseCommit() {
        EditorHostThread.dispatch("binding negative controls", () -> {
            for (boolean listenerFailure : List.of(false, true)) {
                var f = new Fixture();
                var before = f.read();
                f.nativeAbort = false;
                f.rejectListener = listenerFailure;
                f.grid.ignoreKeys = !listenerFailure;
                var result =
                        f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("bad native result"), () -> {
                            f.access.bind(TARGET, points(-1, 0, 1));
                            return null;
                        });
                assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
                assertEquals(before, f.read());
                assertTrue(f.history.isEmpty());
            }
            return null;
        });
    }

    @Test
    void incompleteNativeRecoveryIsNotReportedAsRolledBack() {
        EditorHostThread.dispatch("binding residue", () -> {
            var f = new Fixture();
            f.brokenUndo = true;
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("broken undo"), () -> {
                f.access.bind(TARGET, points(-1, 0, 1));
                throw new IllegalStateException("abort");
            });
            assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
            assertFalse(f.read().axes().isEmpty());
            return null;
        });
    }

    @Test
    void missingUndoSelectorRejectsBeforeRootEdit() {
        EditorHostThread.dispatch("binding preflight", () -> {
            var f = new Fixture(M + "undo.execute-undo");
            var before = f.read();
            var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("unverified"), () -> {
                f.access.bind(TARGET, points(-1, 0, 1));
                return null;
            });
            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals(0, f.begins);
            assertEquals(before, f.read());
            return null;
        });
    }

    /**
     * Kill switch: {@code turboism.editorAmbientEnvelopeJoin=false} restores the fail-closed
     * behaviour for the folded binding write too — inside an ambient root it rejects with the
     * typed ambient rejection before any native edit begins, instead of joining the root.
     */
    @Test
    void killSwitchRejectsBindingWriteInsideAmbientRootBeforeAnyNativeEdit() {
        EditorHostThread.dispatch("binding kill switch", () -> {
            System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
            try {
                var f = new Fixture();
                var before = f.read();
                var result =
                        f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("rejected binding"), () -> {
                            assertThrows(
                                    EditorAmbientTransactionRejection.class,
                                    () -> f.access.bindValues(f.target, List.of(1f)),
                                    "kill switch must restore fail-closed ambient rejection");
                            return null;
                        });
                assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
                assertEquals(0, f.begins, "no native edit may begin");
                assertEquals(before, f.read());
                assertTrue(f.history.isEmpty());
            } finally {
                System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
            }
            return null;
        });
    }

    public interface Listener {
        void changed(Object event);
    }

    public static class NativeGrid {
        final Source data;
        final Map<Float, String> keyShapes = new LinkedHashMap<>();
        int failAt, adds;
        boolean ignoreKeys;

        NativeGrid(Source data) {
            this.data = data;
        }

        public List<Binding> bindings() {
            return data.grid.bindings;
        }

        public List<Row> rows(Guid guid) {
            return data.grid.rows(guid);
        }

        public void add(float value, Guid guid) {
            if (ignoreKeys) return;
            if (bindings().isEmpty()) {
                var axis = new Binding(guid.text());
                axis.keys.clear();
                bindings().add(axis);
                data.grid.rows.replaceAll((id, rows) -> rows.stream()
                        .map(row -> new Row(new AccessKey(List.of(new Coordinate(axis, value)))))
                        .toList());
            }
            bindings().get(0).keys.add(value);
            bindings().get(0).keys.sort(Float::compare);
            keyShapes.putIfAbsent(value, "shape@" + value);
            if (++adds == failAt) throw new IllegalStateException("partial native key insertion");
        }

        public void remove(float value, Guid guid) {
            bindings().get(0).keys.remove(Float.valueOf(value));
            keyShapes.remove(value);
        }

        public void rearrange(Guid guid, List<Float> before, List<Float> after) {
            var current = new ArrayList<>(bindings().get(0).keys);
            var nextKeys = new ArrayList<Float>(current.size());
            var nextShapes = new LinkedHashMap<Float, String>();
            for (float existing : current) {
                int idx = before.indexOf(existing);
                float mapped = idx >= 0 ? after.get(idx) : existing;
                nextKeys.add(mapped);
                nextShapes.put(mapped, keyShapes.getOrDefault(existing, "shape@" + existing));
            }
            nextKeys.sort(Float::compare);
            bindings().get(0).keys.clear();
            bindings().get(0).keys.addAll(nextKeys);
            keyShapes.clear();
            keyShapes.putAll(nextShapes);
        }

        public void clear(Object parameterSet, Guid guid) {
            bindings().clear();
            keyShapes.clear();
            data.grid.rows.replaceAll((id, rows) ->
                    rows.stream().map(row -> new Row(new AccessKey(List.of()))).toList());
        }
    }

    public static class FakeExtendedInterpolationExt {
        int setupCalls;
        int updateCalls;

        public void setupForms(boolean a, boolean b) {
            setupCalls++;
        }

        public void updateForms(boolean a) {
            updateCalls++;
        }
    }

    public static class ExtUndo extends Undo {
        public ExtUndo(String label, Object target, Object extra) {
            super(CURRENT);
        }
    }

    public static class NativeSource {
        final Source data = new Source();
        final NativeGrid grid = new NativeGrid(data);
        final List<Object> extensions = new ArrayList<>();
        int rows = 1, columns = 1;
        boolean quad = true;
        float baseAngle;

        public List<Object> extensions() {
            return extensions;
        }

        public float baseAngle() {
            return baseAngle;
        }

        public List<EditorRotationKeyformAccessTest.RotationForm> rotationForms() {
            return data.forms.stream()
                    .map(f -> new EditorRotationKeyformAccessTest.RotationForm(f.guid.text(), 0))
                    .toList();
        }

        public int rows() {
            return rows;
        }

        public int columns() {
            return columns;
        }

        public boolean quad() {
            return quad;
        }

        NativeSource() {
            data.grid.bindings.clear();
            data.grid.rows.replaceAll((id, rows) ->
                    rows.stream().map(row -> new Row(new AccessKey(List.of()))).toList());
        }

        public Guid guid() {
            return data.guid();
        }

        public float[] positions() {
            return data.positions();
        }

        public float[] uvs() {
            return data.uvs();
        }

        public int[] indices() {
            return data.indices();
        }

        public List<StoredForm> forms() {
            return data.forms();
        }

        public Targets targets() {
            return data.targets();
        }

        public NativeGrid grid() {
            return grid;
        }

        public NativeSource handler() {
            return this;
        }

        public Undo snapshot(String label) {
            return new Undo(CURRENT);
        }
    }

    record State(
            List<Binding> bindings,
            List<List<Float>> keys,
            Map<Float, String> keyShapes,
            Map<String, List<Row>> rows,
            List<float[]> positions,
            List<Integer> orders,
            int warpRows,
            int warpColumns,
            boolean quad,
            boolean present,
            float baseAngle) {
        static State capture(Fixture f) {
            return new State(
                    List.copyOf(f.grid.bindings()),
                    f.grid.bindings().stream().map(b -> List.copyOf(b.keys)).toList(),
                    new LinkedHashMap<>(f.grid.keyShapes),
                    new HashMap<>(f.source.data.grid.rows),
                    f.source.data.forms.stream()
                            .map(form -> form.positions.clone())
                            .toList(),
                    f.source.data.forms.stream().map(form -> form.order).toList(),
                    f.source.rows,
                    f.source.columns,
                    f.source.quad,
                    f.present,
                    f.source.baseAngle);
        }

        void restore(Fixture f) {
            f.source.rows = warpRows;
            f.source.columns = warpColumns;
            f.source.quad = quad;
            f.present = present;
            f.source.baseAngle = baseAngle;
            f.grid.bindings().clear();
            f.grid.bindings().addAll(bindings);
            for (int i = 0; i < bindings.size(); i++) {
                bindings.get(i).keys.clear();
                bindings.get(i).keys.addAll(keys.get(i));
            }
            f.grid.keyShapes.clear();
            f.grid.keyShapes.putAll(keyShapes);
            f.source.data.grid.rows.clear();
            f.source.data.grid.rows.putAll(rows);
            for (int i = 0; i < positions.size(); i++) {
                f.source.data.forms.get(i).positions = positions.get(i).clone();
                f.source.data.forms.get(i).order = orders.get(i);
            }
        }
    }

    public static class Undo {
        final Fixture f;
        final State before;
        State after;
        final List<Listener> listeners = new ArrayList<>();

        Undo(Fixture f) {
            this.f = f;
            before = State.capture(f);
        }

        public boolean listen(Listener listener) {
            if (f.rejectListener) return false;
            listeners.add(listener);
            return true;
        }

        public void undo() {
            if (!f.brokenUndo) before.restore(f);
            listeners.forEach(l -> l.changed(this));
        }

        public void redo() {
            after.restore(f);
            listeners.forEach(l -> l.changed(this));
        }
    }

    public static class Edit extends Undo {
        Edit() {
            super(CURRENT);
        }

        final List<Undo> undos = new ArrayList<>();

        public boolean add(Undo undo, boolean significant) {
            if (++CURRENT.admissions == CURRENT.rejectAt) return false;
            if (!undos.isEmpty()) undos.get(undos.size() - 1).after = State.capture(CURRENT);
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
        final NativeGrid grid = source.grid;
        final List<HistoryEntry> history = new ArrayList<>();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "binding-test", "document", 1, "model", 1, Thread.currentThread());
        VerifiedMemberResolver resolver;
        final EditorParameterBindingAccess access;
        final ParameterBindingTarget target;
        final boolean warp, rotation;
        NativeSource lookupSource = source;
        boolean present = true;
        Edit edit;
        int begins, admissions, rejectAt;
        boolean nativeAbort = true, brokenUndo, rejectListener;

        Fixture() {
            this("");
        }

        Fixture(String excluded) {
            this(excluded, false);
        }

        Fixture(String excluded, boolean warp) {
            this(excluded, warp, false);
        }

        Fixture(String excluded, boolean warp, boolean rotation) {
            this(excluded, warp, rotation, null);
        }

        Fixture(String excluded, boolean warp, boolean rotation, ParameterBindingLifecycleEvents lifecycleEvents) {
            this.warp = warp;
            this.rotation = rotation;
            target = rotation
                    ? ParameterBindingTarget.rotationDeformer(new DeformerId("Rotation"))
                    : warp ? ParameterBindingTarget.warpDeformer(new DeformerId("Warp")) : TARGET;
            if (warp || rotation) {
                source.data.targets.targets.clear();
                source.data.forms.removeIf(form -> form.guid.text().startsWith("m"));
            }
            CURRENT = this;
            resolver = resolver(excluded, warp, rotation);
            access = new EditorParameterBindingAccess(
                    resolver,
                    "model",
                    this,
                    this,
                    PARAM,
                    (id, model) -> assertSame(this, model),
                    (id, src, model, parameter, requested) -> grid.bindings().isEmpty()
                            ? List.of()
                            : List.of(new ParameterBinding(
                                    this.target,
                                    PARAM,
                                    ParameterBindingFamily.KEYFORM_GRID,
                                    pointsArray(grid.bindings().get(0).keys))),
                    (id, src, model, target) -> present ? lookupSource : null,
                    (model, parameter) -> this,
                    coordinator,
                    () -> binding,
                    new CoordinatorAuthoringWriter(coordinator, resolver, () -> binding),
                    null,
                    lifecycleEvents);
        }

        WarpAuthoringSnapshot warpRead() {
            return new EditorWarpAuthoringReadAccess(resolver).read(new DeformerId("Warp"), source);
        }

        RotationAuthoringSnapshot rotationRead() {
            return new EditorRotationAuthoringReadAccess(resolver).read(new DeformerId("Rotation"), source);
        }

        ArtMeshAuthoringSnapshot read() {
            return new EditorArtMeshAuthoringReadAccess(resolver).read(ID, source);
        }

        static List<ParameterBindingPoint> pointsArray(List<Float> keys) {
            return keys.stream()
                    .map(v -> new ParameterBindingPoint(new ParameterBindingPointId("p" + v), v))
                    .toList();
        }

        public static Fixture instance() {
            return CURRENT;
        }

        public Fixture pack() {
            return this;
        }

        public void refresh(boolean immediate) {}

        Runnable afterNextUpdate = () -> {};
        int modelUpdates;

        public void update() {
            modelUpdates++;
            var callback = afterNextUpdate;
            afterNextUpdate = () -> {};
            callback.run();
        }

        public Guid parameterGuid() {
            return new Guid("new-axis");
        }

        public Object unexpected() {
            throw new AssertionError("nested legacy edit or unused selector invoked");
        }

        @Override
        public boolean isCurrent(EditorAuthoringTransactionCoordinator.Binding b) {
            return b.equals(binding);
        }

        @Override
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

        @Override
        public Object beginEdit(EditorAuthoringTransactionCoordinator.Binding b, String label) {
            begins++;
            edit = new Edit();
            return edit;
        }

        @Override
        public void endEdit(EditorAuthoringTransactionCoordinator.Binding b, Object value, boolean abort) {
            if (abort) {
                if (nativeAbort) edit.undo();
            } else {
                if (!edit.undos.isEmpty()) edit.undos.get(edit.undos.size() - 1).after = State.capture(this);
                history.add(new HistoryEntry(history.size(), "bind", true));
            }
        }

        @Override
        public void refresh(EditorAuthoringTransactionCoordinator.Binding b, Set<EditorRefreshRequirement> r) {}

        final List<HistoryEntryDetail> recordedHistoryDetails = new ArrayList<>();

        @Override
        public Optional<String> prepareHistoryMetadata(
                EditorAuthoringTransactionCoordinator.Binding b,
                Object edit,
                String transactionId,
                HistoryEntryDetail detail,
                Optional<HistoryAction> action) {
            recordedHistoryDetails.add(detail);
            return Optional.empty();
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                EditorAuthoringTransactionCoordinator.Binding b,
                HistorySnapshot before,
                HistorySnapshot after,
                String id,
                String label) {
            return Optional.of("bind");
        }

        @Override
        public String diagnosticId(String code, Throwable failure) {
            return code;
        }
    }

    static VerifiedMemberResolver resolver(String excluded, boolean warp) {
        return resolver(excluded, warp, false);
    }

    static VerifiedMemberResolver resolver(String excluded, boolean warp, boolean rotation) {
        return resolver("5.3.02", excluded, warp, rotation);
    }

    static VerifiedMemberResolver resolver(String version, String excluded, boolean warp, boolean rotation) {
        var aliases = new LinkedHashMap<String, StaticSelector>();
        for (var s : EditorArtMeshAuthoringReadAccessTest.selectors()) {
            Class<?> owner = s.ownerInternalName().equals(Source.class.getName().replace('.', '/'))
                    ? NativeSource.class
                    : s.ownerInternalName().equals(Grid.class.getName().replace('.', '/')) ? NativeGrid.class : null;
            if (owner == NativeSource.class) s = method(s.alias(), owner, s.memberName());
            else if (owner == NativeGrid.class)
                s = s.memberName().equals("rows")
                        ? method(s.alias(), owner, "rows", Guid.class)
                        : method(s.alias(), owner, "bindings");
            aliases.put(s.alias(), s);
        }
        for (String alias : EditorParameterBindingWriteSelectorContract.REQUIRED_ALIASES)
            aliases.putIfAbsent(alias, method(alias, Fixture.class, "unexpected"));
        var wired = List.of(
                StaticSelector.staticMethod(
                        M + "app-controller.instance",
                        Fixture.class.getName().replace('.', '/'),
                        "instance",
                        "()L" + Fixture.class.getName().replace('.', '/') + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(M + "app-controller.complete-pack", Fixture.class, "pack"),
                method(M + "complete-pack.update-parameter", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.update-part-palette", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.update-deformer-palette", Fixture.class, "refresh", boolean.class),
                method(M + "complete-pack.repaint-canvas", Fixture.class, "refresh", boolean.class),
                method(M + "model-source.update-instances", Fixture.class, "update"),
                method(M + "parameter-source.guid", Fixture.class, "parameterGuid"),
                method(M + "parameter-controllable-source.handler", NativeSource.class, "handler"),
                method(
                        M + "parameter-controllable-handler.create-undo-for-all-edit",
                        NativeSource.class,
                        "snapshot",
                        String.class),
                method(M + "keyform-grid.add-key", NativeGrid.class, "add", float.class, Guid.class),
                method(M + "keyform-grid.remove-key", NativeGrid.class, "remove", float.class, Guid.class),
                method(
                        M + "keyform-grid.rearrange-keys",
                        NativeGrid.class,
                        "rearrange",
                        Guid.class,
                        List.class,
                        List.class),
                method(M + "keyform-grid.remove-all-key", NativeGrid.class, "clear", Object.class, Guid.class),
                method(M + "model.parameter-set", Fixture.class, "pack"),
                method(M + "undo.add", Edit.class, "add", Undo.class, boolean.class),
                method(M + "undo.add-listener", Undo.class, "listen", Listener.class),
                method(M + "undo.execute-undo", Undo.class, "undo"),
                method(M + "undo.group-undo", Undo.class, "undo"),
                StaticSelector.classSelector(
                        M + "undo-listener.class", Listener.class.getName().replace('.', '/')),
                method(M + "parameter-controllable-source.extensions", NativeSource.class, "extensions"),
                StaticSelector.classSelector(
                        M + "extended-interpolation.class",
                        FakeExtendedInterpolationExt.class.getName().replace('.', '/')),
                method(
                        M + "extended-interpolation.setup-forms",
                        FakeExtendedInterpolationExt.class,
                        "setupForms",
                        boolean.class,
                        boolean.class),
                method(
                        M + "extended-interpolation.update-forms",
                        FakeExtendedInterpolationExt.class,
                        "updateForms",
                        boolean.class),
                StaticSelector.constructor(
                        M + "simple-undo.create",
                        ExtUndo.class.getName().replace('.', '/'),
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC));
        wired.forEach(s -> aliases.put(s.alias(), s));
        if (warp) {
            for (var selector : List.of(
                    method(M + "deformer-source.guid", NativeSource.class, "guid"),
                    method(M + "warp-source.row", NativeSource.class, "rows"),
                    method(M + "warp-source.col", NativeSource.class, "columns"),
                    method(M + "warp-source.quad-transform", NativeSource.class, "quad"),
                    method(M + "warp-source.keyforms", NativeSource.class, "forms"),
                    method(M + "warp-form.positions", StoredForm.class, "positions")))
                aliases.put(selector.alias(), selector);
        }
        var capabilities = new HashSet<>(EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS);
        capabilities.add(EditorParameterBindingWriteSelectorContract.ART_MESH_CAPABILITY_ID);
        capabilities.add(EditorParameterInterpolationSelectorContract.CAPABILITY_ID);
        capabilities.add(
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID);
        if (warp) {
            capabilities.addAll(EditorWarpAuthoringSelectorContract.CAPABILITY_IDS);
            capabilities.add(EditorParameterBindingWriteSelectorContract.WARP_CAPABILITY_ID);
        }
        if (rotation) {
            aliases.put(M + "deformer-source.guid", method(M + "deformer-source.guid", NativeSource.class, "guid"));
            aliases.put(
                    M + "rotation-source.base-angle",
                    method(M + "rotation-source.base-angle", NativeSource.class, "baseAngle"));
            aliases.put(
                    M + "rotation-source.keyforms",
                    method(M + "rotation-source.keyforms", NativeSource.class, "rotationForms"));
            aliases.put(
                    "cubism.editor-history.semantic.form.guid",
                    method(
                            "cubism.editor-history.semantic.form.guid",
                            EditorRotationKeyformAccessTest.RotationForm.class,
                            "guid"));
            for (String[] member : List.of(
                    new String[] {"angle", "angle"},
                    new String[] {"origin-x", "x"},
                    new String[] {"origin-y", "y"},
                    new String[] {"scale", "scale"},
                    new String[] {"reflect-x", "rx"},
                    new String[] {"reflect-y", "ry"}))
                aliases.put(
                        M + "rotation-form." + member[0],
                        method(
                                M + "rotation-form." + member[0],
                                EditorRotationKeyformAccessTest.RotationForm.class,
                                member[1]));
            capabilities.addAll(EditorRotationAuthoringSelectorContract.CAPABILITY_IDS);
            capabilities.add(EditorParameterBindingWriteSelectorContract.ROTATION_CAPABILITY_ID);
        }
        return TestVerifiedResolvers.create(
                version,
                EditorParameterBindingWriteSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                aliases.values().stream()
                        .filter(s -> !s.alias().equals(excluded))
                        .toList(),
                Fixture.class.getClassLoader());
    }
}
