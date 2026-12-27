package dev.turboism.adapter.cubism.editor.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class EditorAuthoringTransactionCoordinatorTest {

    @Test
    void batchCreationRegistersEveryIdentityForDependentRecovery() {
        final var f = new BindingFixture();
        final var first = new Object();
        final var second = new Object();
        final var removed = new AtomicBoolean();
        final var observed = new AtomicBoolean();
        final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("batch recovery"), () -> {
            f.coordinator.mutateCreatedMany(
                    f.binding,
                    List.of(first, second),
                    new EditorUndoContribution(
                            "create-batch",
                            "batch",
                            "Create batch",
                            (edit, label) -> {},
                            () -> {},
                            () -> true,
                            () -> removed.set(true),
                            removed::get,
                            Set.of()));
            f.coordinator.mutate(
                    f.binding,
                    new EditorUndoContribution(
                            "dependent",
                            "second",
                            "Dependent",
                            (edit, label) -> {},
                            () -> removed.set(true),
                            () -> true,
                            () -> {},
                            () -> {
                                assertTrue(f.coordinator.isCreatedTargetRestored(f.binding, first));
                                assertTrue(f.coordinator.isCreatedTargetRestored(f.binding, second));
                                assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, new Object()));
                                observed.set(true);
                                return true;
                            },
                            Set.of()));
            throw new IllegalStateException("rollback");
        });
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertTrue(observed.get());
        assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, second));
    }

    @Test
    void createdTargetRestorationIsIdentityAndRootScoped() {
        final var f = new BindingFixture();
        final Object target = new String("same-id");
        final Object replacement = new String("same-id");
        final var removed = new AtomicBoolean();
        final var observed = new AtomicBoolean();
        final var foreign = new EditorAuthoringTransactionCoordinator.Binding(
                "other-plugin", "other-document", 1, "model-1", 1, Thread.currentThread());
        final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("owned creation"), () -> {
            f.coordinator.mutateCreated(
                    f.binding,
                    target,
                    new EditorUndoContribution(
                            "create",
                            "target",
                            "Create",
                            (edit, label) -> {},
                            () -> {},
                            () -> true,
                            () -> removed.set(true),
                            removed::get,
                            Set.of()));
            assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, target));
            f.coordinator.mutate(
                    f.binding,
                    new EditorUndoContribution(
                            "dependent",
                            "target",
                            "Dependent",
                            (edit, label) -> {},
                            () -> removed.set(true),
                            () -> true,
                            () -> {},
                            () -> {
                                assertTrue(f.coordinator.isCreatedTargetRestored(f.binding, target));
                                assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, replacement));
                                assertFalse(f.coordinator.isCreatedTargetRestored(foreign, target));
                                observed.set(true);
                                return true;
                            },
                            Set.of()));
            throw new IllegalStateException("rollback");
        });
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertTrue(observed.get());
        assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, target));
        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("later root"), () -> {
            f.coordinator.mutate(
                    f.binding,
                    new EditorUndoContribution(
                            "later",
                            "target",
                            "Later",
                            (edit, label) -> {},
                            () -> {},
                            () -> true,
                            () -> {},
                            () -> {
                                assertFalse(f.coordinator.isCreatedTargetRestored(f.binding, target));
                                return true;
                            },
                            Set.of()));
            throw new IllegalStateException("rollback later root");
        });
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, next.outcome());
    }

    @Test
    void capturesEachActualAfterBeforeTheNextPrimitiveMutatesTheSameTarget() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<Integer> observed = new ArrayList<>();
        final var result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Captured group"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding, capturedContribution(value, 0, 1).withCaptureAfter(() -> {
                                observed.add(value.get());
                                return captureDetail(0, value.get());
                            }));
                    fixture.coordinator.mutate(
                            fixture.binding, capturedContribution(value, 1, 2).withCaptureAfter(() -> {
                                observed.add(value.get());
                                return captureDetail(1, value.get());
                            }));
                    return null;
                });
        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(List.of(1, 2), observed);
        assertEquals(fixture.host.lastSemanticDetail, fixture.host.detailObservedAtEnd);
        final var detail = fixture.host.lastSemanticDetail.orElseThrow();
        assertEquals(
                List.of("1", "2"),
                detail.group().orElseThrow().children().stream()
                        .map(child -> child.changes().get(0).after().orElseThrow())
                        .toList());
        value.set(3);
        assertEquals(
                "1",
                detail.group()
                        .orElseThrow()
                        .children()
                        .get(0)
                        .changes()
                        .get(0)
                        .after()
                        .orElseThrow());
    }

    @Test
    void readbackFailureDegradesWithoutRollingBackValidMutation() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        fixture.coordinator.mutate(
                fixture.binding, capturedContribution(value, 0, 1).withCaptureAfter(() -> {
                    throw new IllegalStateException("readback unavailable");
                }));
        assertEquals(1, value.get());
        assertEquals(1, fixture.host.commitCount);
        final var detail = fixture.host.lastSemanticDetail.orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.empty(), detail.changes().get(0).after());
        assertEquals(Optional.of("history.capture.after-unavailable"), detail.degradationCode());
    }

    @Test
    void changedBeforeIdentityFromReadbackCannotReplaceCapturedBefore() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        fixture.coordinator.mutate(
                fixture.binding,
                capturedContribution(value, 0, 1).withCaptureAfter(() -> captureDetail(99, value.get())));
        final var detail = fixture.host.lastSemanticDetail.orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("0"), detail.changes().get(0).before());
        assertEquals(Optional.empty(), detail.changes().get(0).after());
    }

    @Test
    void relationReadbackFailurePreservesBeforeAndMarksAfterUnknown() {
        final BindingFixture fixture = new BindingFixture();
        fixture.coordinator.mutate(
                fixture.binding,
                relationContribution("test.relation.failure", "Child", "A", "B").withCaptureAfter(() -> {
                    throw new IllegalStateException("relation unavailable");
                }));

        final HistoryChange change =
                fixture.host.lastSemanticDetail.orElseThrow().changes().get(0);
        final HistoryRelationChange relation = change.relation().orElseThrow();
        assertEquals(HistoryRelationChange.Kind.PART_MEMBERSHIP, relation.kind());
        assertEquals("A", relation.before().target().orElseThrow().id().orElseThrow());
        assertEquals(HistoryRelationChange.State.UNKNOWN, relation.after().state());
        assertEquals(Optional.empty(), relation.after().target());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                fixture.host.lastSemanticDetail.orElseThrow().detailLevel());
    }

    @Test
    void relationReadbackMayReplaceOnlyTheActualAfterEndpoint() {
        final BindingFixture fixture = new BindingFixture();
        fixture.coordinator.mutate(
                fixture.binding,
                relationContribution("test.relation.readback", "Child", "A", "B")
                        .withCaptureAfter(() -> relationDetail("test.relation.readback", "Child", "A", "C")));

        final HistoryRelationChange relation = fixture.host
                .lastSemanticDetail
                .orElseThrow()
                .changes()
                .get(0)
                .relation()
                .orElseThrow();
        assertEquals("A", relation.before().target().orElseThrow().id().orElseThrow());
        assertEquals("C", relation.after().target().orElseThrow().id().orElseThrow());
    }

    @Test
    void groupedRelationsPreserveAtoBtoCEndpointsAndDistinctHistoricalTargets() {
        final BindingFixture fixture = new BindingFixture();
        final var result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Relation group"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding, relationContribution("test.relation.a-b", "Child at A", "A", "B"));
                    fixture.coordinator.mutate(
                            fixture.binding, relationContribution("test.relation.b-c", "Child at B", "B", "C"));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        final HistoryEntryDetail detail = fixture.host.lastSemanticDetail.orElseThrow();
        assertEquals(
                List.of("Child at A", "Child at B"),
                detail.targets().stream()
                        .map(target -> target.displayName().orElseThrow())
                        .toList());
        final List<HistoryEntryDetail> children = detail.group().orElseThrow().children();
        assertEquals(2, children.size());
        final HistoryRelationChange first =
                children.get(0).changes().get(0).relation().orElseThrow();
        final HistoryRelationChange second =
                children.get(1).changes().get(0).relation().orElseThrow();
        assertEquals("A", first.before().target().orElseThrow().id().orElseThrow());
        assertEquals("B", first.after().target().orElseThrow().id().orElseThrow());
        assertEquals("B", second.before().target().orElseThrow().id().orElseThrow());
        assertEquals("C", second.after().target().orElseThrow().id().orElseThrow());
    }

    @Test
    void preparedIdentityMustActuallyAppearInCommittedHistory() {
        final BindingFixture fixture = new BindingFixture();
        fixture.host.preparedId = Optional.of("not-in-history");
        final AtomicInteger value = new AtomicInteger();
        final var result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Root mismatch"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding,
                            capturedContribution(value, 0, 1).withCaptureAfter(() -> captureDetail(0, value.get())));
                    return null;
                });
        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertEquals(Optional.empty(), result.receipt().orElseThrow().historyEntryId());
        assertEquals(Optional.empty(), fixture.host.lastSemanticDetail);
    }

    private static EditorUndoContribution capturedContribution(
            final AtomicInteger value, final int before, final int actual) {
        return new EditorUndoContribution(
                "test.capture",
                "target-1",
                "Capture",
                (edit, label) -> {},
                () -> value.set(actual),
                () -> value.get() == actual,
                () -> value.set(before),
                () -> value.get() == before,
                Set.of(),
                captureDetail(before, 999));
    }

    private static HistoryEntryDetail captureDetail(final int before, final int after) {
        return new HistoryEntryDetail(
                "Capture",
                HistoryAction.DetailLevel.FULL,
                dev.turboism.sdk.cubism.history.HistoryOrigin.turboism("plugin.test", "test.capture"),
                List.of(new dev.turboism.sdk.cubism.history.HistoryTarget(
                        "PARAMETER", Optional.of("ParamX"), Optional.empty())),
                List.of(dev.turboism.sdk.cubism.history.HistoryChange.set(
                        0, "value", Integer.toString(before), Integer.toString(after))),
                Optional.empty(),
                Optional.empty());
    }

    private static EditorUndoContribution relationContribution(
            final String operationId, final String childName, final String beforeId, final String afterId) {
        return new EditorUndoContribution(
                operationId,
                "same-child-identity",
                "Relation " + operationId,
                (edit, label) -> {},
                () -> {},
                () -> true,
                () -> {},
                () -> true,
                Set.of(),
                relationDetail(operationId, childName, beforeId, afterId));
    }

    private static HistoryEntryDetail relationDetail(
            final String operationId, final String childName, final String beforeId, final String afterId) {
        final HistoryTarget child = new HistoryTarget("ART_MESH", Optional.of("ChildId"), Optional.of(childName));
        final HistoryTarget before = new HistoryTarget("PART", Optional.of(beforeId), Optional.of("Part " + beforeId));
        final HistoryTarget after = new HistoryTarget("PART", Optional.of(afterId), Optional.of("Part " + afterId));
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(before)),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(after)));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));
        return new HistoryEntryDetail(
                "Relation " + beforeId + " to " + afterId,
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("plugin.test", operationId),
                List.of(child),
                List.of(change),
                Optional.empty(),
                Optional.empty());
    }

    @Test
    void readOnlyCallbackCreatesNoNativeEditAndNoHistoryEntry() {
        final BindingFixture fixture = new BindingFixture();

        final AuthoringTransactionResult<Integer> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Read only"), () -> 7);

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertEquals(Optional.of(7), result.value());
        assertEquals(0, fixture.host.beginCount);
        assertEquals(0, fixture.host.commitCount);
        assertEquals(0, fixture.host.abortCount);
        assertEquals(0, fixture.host.refreshCount);
        assertEquals(
                result.receipt().orElseThrow().historyBefore(),
                result.receipt().orElseThrow().historyAfter());
    }

    @Test
    void firstChangedContributionLazilyOpensOneEditAndLaterContributionsJoinIt() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<Object> admittedEdits = new ArrayList<>();

        final AuthoringTransactionResult<Integer> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Adjust eye glues"), () -> {
                    fixture.coordinator.mutate(fixture.binding, contribution("left", value, 0, 1, admittedEdits, true));
                    fixture.coordinator.mutate(
                            fixture.binding, contribution("right", value, 1, 2, admittedEdits, true));
                    return value.get();
                });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(Optional.of(2), result.value());
        assertEquals(1, fixture.host.beginCount);
        assertEquals(1, fixture.host.commitCount);
        assertEquals(0, fixture.host.abortCount);
        assertEquals(1, fixture.host.refreshCount);
        assertEquals(2, admittedEdits.size());
        assertSame(admittedEdits.get(0), admittedEdits.get(1));
        assertEquals(
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS),
                fixture.host.lastRefresh);
        assertTrue(result.receipt().orElseThrow().historyEntryId().isPresent());
        assertNotEquals(
                result.receipt().orElseThrow().historyBefore(),
                result.receipt().orElseThrow().historyAfter());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                fixture.host.lastSemanticDetail.orElseThrow().detailLevel());
        assertEquals(2, fixture.host.lastSemanticDetail.orElseThrow().targets().size());
        assertEquals(
                2,
                fixture.host
                        .lastSemanticDetail
                        .orElseThrow()
                        .group()
                        .orElseThrow()
                        .children()
                        .size());
    }

    @Test
    void standaloneContributionUsesTheSameRootScopeSemantics() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();

        fixture.coordinator.mutate(fixture.binding, contribution("standalone", value, 0, 1, new ArrayList<>(), true));

        assertEquals(1, value.get());
        assertEquals(1, fixture.host.beginCount);
        assertEquals(1, fixture.host.commitCount);
        assertEquals(1, fixture.host.history().entries().size());
    }

    @Test
    void nestedRootIsRejectedWithoutInvokingItsCallback() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicBoolean nestedInvoked = new AtomicBoolean();

        final AuthoringTransactionResult<AuthoringTransactionResult<String>> outer = fixture.coordinator.execute(
                fixture.binding,
                AuthoringTransactionOptions.of("Outer"),
                () -> fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Nested"), () -> {
                    nestedInvoked.set(true);
                    return "unexpected";
                }));

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, outer.outcome());
        assertEquals(
                AuthoringTransactionOutcome.REJECTED_SCOPE,
                outer.value().orElseThrow().outcome());
        assertFalse(nestedInvoked.get());
        assertEquals(0, fixture.host.beginCount);
    }

    @Test
    void changedCallbackFailureAbortsAndCompensatesInReverseOrder() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<String> compensationOrder = new ArrayList<>();

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Fail and restore"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding,
                            contribution("first", value, 0, 1, new ArrayList<>(), true, compensationOrder));
                    fixture.coordinator.mutate(
                            fixture.binding,
                            contribution("second", value, 1, 2, new ArrayList<>(), true, compensationOrder));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(0, value.get());
        assertEquals(List.of("second", "first"), compensationOrder);
        assertEquals(1, fixture.host.abortCount);
        assertEquals(0, fixture.host.commitCount);
        assertEquals(0, fixture.host.history().entries().size());
    }

    @Test
    void callbackErrorAbortsCompensatesInReverseAndClearsAmbientScope() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<String> order = new ArrayList<>();
        final AssertionError original = new AssertionError("callback failed");

        assertSame(
                original,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.execute(
                                fixture.binding, AuthoringTransactionOptions.of("Error recovery"), () -> {
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            contribution("first", value, 0, 1, new ArrayList<>(), true, order));
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            contribution("second", value, 1, 2, new ArrayList<>(), true, order));
                                    throw original;
                                })));

        assertEquals(0, value.get());
        assertEquals(List.of("second", "first"), order);
        assertEquals(1, fixture.host.abortCount);
        assertEquals(1, fixture.host.endAttempts);
        assertTrue(fixture.host.history().entries().isEmpty());
        assertEquals(
                AuthoringTransactionOutcome.NO_CHANGE,
                fixture.coordinator
                        .execute(fixture.binding, AuthoringTransactionOptions.of("Next root"), () -> 7)
                        .outcome());
    }

    @Test
    void abortErrorDoesNotReplaceCallbackErrorOrSkipCompensation() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final AssertionError original = new AssertionError("callback failed");
        final AssertionError abortFailure = new AssertionError("abort failed");
        fixture.host.endError = abortFailure;

        assertSame(
                original,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.execute(
                                fixture.binding, AuthoringTransactionOptions.of("Abort error"), () -> {
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            contribution("changed", value, 0, 1, new ArrayList<>(), true));
                                    throw original;
                                })));

        assertEquals(0, value.get());
        assertEquals(1, fixture.host.endAttempts);
        assertEquals(List.of(abortFailure), List.of(original.getSuppressed()));
    }

    @Test
    void compensationErrorDoesNotSkipEarlierTargetsOrReplaceCallbackError() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger first = new AtomicInteger();
        final AtomicInteger second = new AtomicInteger();
        final AssertionError original = new AssertionError("callback failed");
        final AssertionError restoreFailure = new AssertionError("compensation failed");

        assertSame(
                original,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.execute(
                                fixture.binding, AuthoringTransactionOptions.of("Compensation error"), () -> {
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            contribution("first", first, 0, 1, new ArrayList<>(), true));
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            new EditorUndoContribution(
                                                    "test.write.second",
                                                    "second",
                                                    "Second",
                                                    (edit, label) -> {},
                                                    () -> second.set(1),
                                                    () -> second.get() == 1,
                                                    () -> {
                                                        throw restoreFailure;
                                                    },
                                                    () -> second.get() == 0,
                                                    Set.of()));
                                    throw original;
                                })));

        assertEquals(0, first.get());
        assertEquals(1, second.get());
        assertEquals(1, fixture.host.abortCount);
        assertEquals(List.of(restoreFailure), List.of(original.getSuppressed()));
    }

    @Test
    void refreshErrorAbortsBeforeNativeCommitAndRestoresMutation() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final AssertionError original = new AssertionError("refresh failed");
        fixture.host.refreshError = original;

        assertSame(
                original,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.mutate(
                                fixture.binding, contribution("changed", value, 0, 1, new ArrayList<>(), true))));

        assertEquals(0, value.get());
        assertEquals(1, fixture.host.abortCount);
        assertEquals(0, fixture.host.commitCount);
        assertEquals(1, fixture.host.endAttempts);
    }

    @Test
    void nativeEndErrorIsNeverRetriedAndStillRestoresMutation() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final AssertionError original = new AssertionError("native close uncertain");
        fixture.host.endError = original;

        assertSame(
                original,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.mutate(
                                fixture.binding, contribution("changed", value, 0, 1, new ArrayList<>(), true))));

        assertEquals(0, value.get());
        assertEquals(1, fixture.host.endAttempts);
        assertEquals(1, original.getSuppressed().length);
        assertTrue(original.getSuppressed()[0].getMessage().contains("uncertain"));
    }

    @Test
    void cleanupErrorAfterOrdinaryFailureIsPropagatedAfterOtherCompensations() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger first = new AtomicInteger();
        final IllegalStateException original = new IllegalStateException("callback failed");
        final AssertionError cleanup = new AssertionError("restore failed");

        assertSame(
                cleanup,
                assertThrows(
                        AssertionError.class,
                        () -> fixture.coordinator.execute(
                                fixture.binding, AuthoringTransactionOptions.of("Fatal cleanup"), () -> {
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            contribution("first", first, 0, 1, new ArrayList<>(), true));
                                    fixture.coordinator.mutate(
                                            fixture.binding,
                                            new EditorUndoContribution(
                                                    "test.write.second",
                                                    "second",
                                                    "Second",
                                                    (edit, label) -> {},
                                                    () -> {},
                                                    () -> true,
                                                    () -> {
                                                        throw cleanup;
                                                    },
                                                    () -> false,
                                                    Set.of()));
                                    throw original;
                                })));

        assertEquals(0, first.get());
        assertEquals(1, fixture.host.abortCount);
        assertEquals(List.of(original), List.of(cleanup.getSuppressed()));
    }

    @Test
    void unverifiableCompensationReturnsRecoveryFailed() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Failed recovery"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding, contribution("broken", value, 0, 1, new ArrayList<>(), false));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertEquals(1, value.get());
        assertEquals(Optional.of("authoring.recovery-failed"), result.diagnosticId());
        assertEquals(
                "Authoring rollback verification failed: test.write.broken on target-broken",
                fixture.host.lastDiagnosticFailure.getMessage());
        assertEquals(0, fixture.host.lastDiagnosticFailure.getSuppressed().length);
        assertEquals(1, fixture.host.abortCount);
    }

    @Test
    void providerParticipationMayUseAnInternalOwnerInsideThePluginRoot() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator.Binding provider =
                new EditorAuthoringTransactionCoordinator.Binding(
                        "runtime.editor-model",
                        fixture.binding.documentIdentity(),
                        fixture.binding.documentGeneration(),
                        fixture.binding.modelIdentity(),
                        fixture.binding.modelGeneration(),
                        Thread.currentThread());

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Provider child"), () -> {
                    fixture.coordinator.mutate(
                            provider, contribution("provider", value, 0, 1, new ArrayList<>(), true));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(1, value.get());
        assertEquals(1, fixture.host.beginCount);
        assertEquals(1, fixture.host.commitCount);
    }

    @Test
    void mismatchedDocumentParticipationRejectsAndDoesNotOpenAnotherEdit() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator.Binding other = new EditorAuthoringTransactionCoordinator.Binding(
                "runtime.editor-model",
                "document-2",
                fixture.binding.documentGeneration(),
                fixture.binding.modelIdentity(),
                fixture.binding.modelGeneration(),
                Thread.currentThread());

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Mismatched child"), () -> {
                    fixture.coordinator.mutate(other, contribution("wrong", value, 0, 1, new ArrayList<>(), true));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.REJECTED_SCOPE, result.outcome());
        assertEquals(0, value.get());
        assertEquals(0, fixture.host.beginCount);
    }

    @Test
    void uncertainNativeEndFailureIsNeverRetried() {
        final BindingFixture fixture = new BindingFixture();
        fixture.host.failEnd = true;
        final AtomicInteger value = new AtomicInteger();

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Uncertain native close"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding, contribution("changed", value, 0, 1, new ArrayList<>(), true));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertEquals(1, fixture.host.endAttempts);
    }

    @Test
    void unexpectedHistoryShapeAfterCommitReturnsRecoveryFailed() {
        final BindingFixture fixture = new BindingFixture();
        fixture.host.entriesPerCommit = 2;
        final AtomicInteger value = new AtomicInteger();

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Ambiguous history"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding, contribution("changed", value, 0, 1, new ArrayList<>(), true));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertEquals(Optional.of("authoring.history-unverified"), result.diagnosticId());
        assertEquals(1, fixture.host.commitCount);
    }

    /**
     * Regression: an {@code Error} raised by {@code host.history} after the shared
     * {@code editScopeGate} CAS succeeds — before the ambient scope exists — must still
     * release the gate. A leaked gate wedges every sibling coordinator and edit session
     * sharing it across threads.
     */
    @Test
    void historyErrorBeforeScopeReleasesTheSharedEditScopeGate() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicBoolean gate = new AtomicBoolean();
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(fixture.host, gate);
        final AssertionError failure = new AssertionError("history capture failed");
        fixture.host.historyError = failure;

        assertSame(
                failure,
                assertThrows(
                        AssertionError.class,
                        () -> coordinator.execute(
                                fixture.binding, AuthoringTransactionOptions.of("History error"), () -> "unreached")));
        assertFalse(gate.get());

        // A sibling root over the same gate must still be admitted after the Error path.
        fixture.host.historyError = null;
        final EditorAuthoringTransactionCoordinator sibling =
                new EditorAuthoringTransactionCoordinator(fixture.host, gate);
        assertEquals(
                AuthoringTransactionOutcome.NO_CHANGE,
                sibling.execute(fixture.binding, AuthoringTransactionOptions.of("Next root"), () -> 7)
                        .outcome());
    }

    @Test
    void authoringTransactionLifecycleEventsHonorBeforeVetoBeforeGateAndCoverAllOutcomesWithoutVetoOnRollback()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.authoring-tx.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<AuthoringTransactionLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            final AtomicBoolean gateObservedDuringVeto = new AtomicBoolean(false);
            final AtomicBoolean gate = new AtomicBoolean(false);
            final CountDownLatch afterLatch = new CountDownLatch(3);

            bus.subscribe(AuthoringTransactionLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                gateObservedDuringVeto.set(gate.get());
                if (vetoNext.get()) {
                    event.cancel("tx-vetoed");
                }
            });
            bus.subscribe(AuthoringTransactionLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(AuthoringTransactionLifecycleEvent.On.class, recorded::add);
            bus.subscribe(AuthoringTransactionLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.countDown();
            });

            final BindingFixture fixture = new BindingFixture();
            final AuthoringTransactionLifecycleEvents lifecycleEvents = new AuthoringTransactionLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(fixture.host, gate, lifecycleEvents);

            // 1. Vetoed execute short-circuits BEFORE acquiring editScopeGate with no Before/On/After.
            vetoNext.set(true);
            final AtomicBoolean workRan = new AtomicBoolean(false);
            final AuthoringTransactionResult<String> vetoedResult =
                    coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Vetoed Tx"), () -> {
                        workRan.set(true);
                        return "never";
                    });
            assertEquals(AuthoringTransactionOutcome.REJECTED_SCOPE, vetoedResult.outcome());
            assertFalse(workRan.get());
            assertFalse(gate.get());
            assertFalse(gateObservedDuringVeto.get(), "BeforeVeto must run before acquiring editScopeGate");
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof AuthoringTransactionLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 2. Admitted NO_CHANGE, COMMITTED, and ROLLED_BACK emit Before -> On -> After;
            // rollback never emits an extra BeforeVeto.
            vetoNext.set(false);
            assertEquals(
                    AuthoringTransactionOutcome.NO_CHANGE,
                    coordinator
                            .execute(fixture.binding, AuthoringTransactionOptions.of("No Change"), () -> "ok")
                            .outcome());
            assertEquals(
                    AuthoringTransactionOutcome.COMMITTED,
                    coordinator
                            .execute(fixture.binding, AuthoringTransactionOptions.of("Commit"), () -> {
                                coordinator.mutate(
                                        fixture.binding,
                                        new EditorUndoContribution(
                                                "op",
                                                "t1",
                                                "Op",
                                                (edit, label) -> {},
                                                () -> {},
                                                () -> true,
                                                () -> {},
                                                () -> true,
                                                Set.of()));
                                return "committed";
                            })
                            .outcome());
            assertEquals(
                    AuthoringTransactionOutcome.ROLLED_BACK,
                    coordinator
                            .execute(fixture.binding, AuthoringTransactionOptions.of("Rollback"), () -> {
                                coordinator.mutate(
                                        fixture.binding,
                                        new EditorUndoContribution(
                                                "op",
                                                "t2",
                                                "Op",
                                                (edit, label) -> {},
                                                () -> {},
                                                () -> true,
                                                () -> {},
                                                () -> true,
                                                Set.of()));
                                throw new IllegalStateException("boom");
                            })
                            .outcome());

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Expected 3 After events");
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(AuthoringTransactionLifecycleEvent.BeforeVeto.class::isInstance)
                            .count(),
                    "Rollback/recovery must never emit a second BeforeVeto");
            assertEquals(
                    List.of(
                            AuthoringTransactionOutcome.NO_CHANGE,
                            AuthoringTransactionOutcome.COMMITTED,
                            AuthoringTransactionOutcome.ROLLED_BACK),
                    recorded.stream()
                            .filter(AuthoringTransactionLifecycleEvent.After.class::isInstance)
                            .map(AuthoringTransactionLifecycleEvent.After.class::cast)
                            .map(AuthoringTransactionLifecycleEvent.After::outcome)
                            .toList());

            // 3. If lifecycleEvents.before(...) fails with a fatal Error, ambient ThreadLocal and
            // editScopeGate must not leak, and no orphan After event may be emitted.
            recorded.clear();
            final AtomicBoolean throwOnBefore = new AtomicBoolean(true);
            bus.subscribe(AuthoringTransactionLifecycleEvent.Before.class, event -> {
                if (throwOnBefore.compareAndSet(true, false)) {
                    throw new UnknownError("simulated-before-failure");
                }
            });
            assertThrows(
                    UnknownError.class,
                    () -> coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Before Boom"), () -> {
                        throw new AssertionError("work must not run when before fails");
                    }));
            assertFalse(coordinator.ambientScopeActive(), "ambient ThreadLocal must not leak when before throws");
            assertFalse(gate.get(), "editScopeGate must be released when before throws");
            final CountDownLatch followUpAfter = new CountDownLatch(1);
            bus.subscribe(AuthoringTransactionLifecycleEvent.After.class, event -> {
                if ("After Recovery".equals(event.label())) {
                    followUpAfter.countDown();
                }
            });
            final AuthoringTransactionResult<String> followUp =
                    coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("After Recovery"), () -> "ok");
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, followUp.outcome());
            assertTrue(followUpAfter.await(5, TimeUnit.SECONDS), "Follow-up transaction should emit After");
            assertTrue(
                    recorded.stream()
                            .filter(AuthoringTransactionLifecycleEvent.After.class::isInstance)
                            .noneMatch(event -> "Before Boom".equals(event.label())),
                    "No orphan After event may be emitted when Before did not complete");
        } finally {
            scheduler.shutdown();
        }
    }

    /**
     * Rollback byte-parity: a transaction made only of coordinator-native contributions must
     * keep the wave-1 recovery path verbatim — no {@code undo.group-undo} call, plain
     * reverse-order compensation, aborting end.
     */
    @Test
    void pureCoordinatorRollbackDoesNotInvokeNativeGroupUndo() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<String> compensationOrder = new ArrayList<>();

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Pure coordinator rollback"), () -> {
                    fixture.coordinator.mutate(
                            fixture.binding,
                            contribution("first", value, 0, 1, new ArrayList<>(), true, compensationOrder));
                    fixture.coordinator.mutate(
                            fixture.binding,
                            contribution("second", value, 1, 2, new ArrayList<>(), true, compensationOrder));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(0, value.get());
        assertEquals(0, fixture.host.groupUndoCount, "pure coordinator rollback must not invoke undo.group-undo");
        assertEquals(List.of("end:true"), fixture.host.order);
        assertEquals(List.of("second", "first"), compensationOrder);
        assertEquals(1, fixture.host.abortCount);
        assertTrue(fixture.host.history().entries().isEmpty());
    }

    /**
     * A migrated hand-written envelope joins via {@code mutateEnvelope}; commit admits its
     * Undo into the shared root edit without opening a nested bracket.
     */
    @Test
    void envelopeContributionInsideTransactionCommitsIntoTheSharedRootEdit() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<Object> admittedEdits = new ArrayList<>();

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Envelope join"), () -> {
                    fixture.coordinator.mutateEnvelope(envelopeContribution(
                            "env", value, 0, 1, fixture.coordinator, admittedEdits, new ArrayList<>()));
                    fixture.coordinator.mutate(
                            fixture.binding, contribution("native", value, 1, 2, admittedEdits, true));
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(2, value.get());
        assertEquals(1, fixture.host.beginCount, "one root edit for both contributions");
        assertEquals(2, admittedEdits.size());
        assertSame(admittedEdits.get(0), admittedEdits.get(1), "envelope and native contributions share the root edit");
        assertEquals(0, fixture.host.groupUndoCount);
    }

    /**
     * Rollback with at least one envelope contribution must run {@code undo.group-undo} while
     * the root bracket is still open, then abort the bracket.
     */
    @Test
    void envelopeContributionRollbackRunsGroupUndoBeforeAbortingTheEdit() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        fixture.host.groupUndoAction = () -> value.set(0);

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Envelope rollback"), () -> {
                    fixture.coordinator.mutateEnvelope(envelopeContribution(
                            "env", value, 0, 1, fixture.coordinator, new ArrayList<>(), new ArrayList<>()));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(0, value.get());
        assertEquals(1, fixture.host.groupUndoCount);
        assertEquals(
                List.of("group-undo", "end:true"),
                fixture.host.order,
                "group-undo must precede the aborting edit-mode.end");
        assertEquals(1, fixture.host.abortCount);
        assertTrue(fixture.host.history().entries().isEmpty());
    }

    /**
     * The legA3EditModeCancel defect class, transaction side: with a pre-existing redo
     * tail the abort path ({@code group-undo} + {@code endEdit(true)}) never commits and
     * never reverts, so the tail must survive rollback untouched.
     */
    @Test
    void envelopeRollbackPreservesAPreExistingRedoTail() {
        final BindingFixture fixture = new BindingFixture();
        for (int i = 0; i < 7; i++) {
            fixture.host.entries.add(new HistoryEntry(i, "pre-" + i, true));
        }
        fixture.host.position = 6;
        final AtomicInteger value = new AtomicInteger();
        fixture.host.groupUndoAction = () -> value.set(0);

        final AuthoringTransactionResult<Void> result =
                fixture.coordinator.execute(fixture.binding, AuthoringTransactionOptions.of("Tail rollback"), () -> {
                    fixture.coordinator.mutateEnvelope(envelopeContribution(
                            "env", value, 0, 1, fixture.coordinator, new ArrayList<>(), new ArrayList<>()));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(1, fixture.host.groupUndoCount);
        assertEquals(List.of("group-undo", "end:true"), fixture.host.order);
        assertEquals(7, fixture.host.entries.size());
        assertEquals(6, fixture.host.position);
    }

    /**
     * When the native group undo already restored an envelope contribution (flag-probe
     * restored), the reverse-order compensation must skip it.
     */
    @Test
    void groupUndoRestoreSkipsCompensationForRestoredEnvelopeContributions() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<String> compensationOrder = new ArrayList<>();

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Restored by group undo"), () -> {
                    fixture.coordinator.mutateEnvelope(envelopeContribution(
                            "env", value, 0, 1, fixture.coordinator, new ArrayList<>(), compensationOrder));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(1, fixture.host.groupUndoCount);
        assertTrue(
                compensationOrder.isEmpty(),
                "restored() proved the group undo rewound the contribution; compensation skips it");
    }

    /**
     * Partial native recovery: the fake group undo rewinds only the first contribution; the
     * second's real readback reports unrestored, its compensation runs, and rollback succeeds.
     */
    @Test
    void partialGroupUndoLeavesUnrestoredContributionToCompensation() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger first = new AtomicInteger();
        final AtomicInteger second = new AtomicInteger();
        final List<String> compensationOrder = new ArrayList<>();
        fixture.host.groupUndoAction = () -> first.set(0);

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Partial group undo"), () -> {
                    fixture.coordinator.mutateEnvelope(new EditorUndoContribution(
                            "envelope.write.first",
                            "envelope-target-first",
                            "First",
                            (edit, label) -> {},
                            () -> first.set(1),
                            () -> first.get() == 1,
                            () -> {
                                compensationOrder.add("first");
                                first.set(0);
                            },
                            () -> first.get() == 0,
                            Set.of()));
                    fixture.coordinator.mutateEnvelope(new EditorUndoContribution(
                            "envelope.write.second",
                            "envelope-target-second",
                            "Second",
                            (edit, label) -> {},
                            () -> second.set(1),
                            () -> second.get() == 1,
                            () -> {
                                compensationOrder.add("second");
                                second.set(0);
                            },
                            () -> second.get() == 0,
                            Set.of()));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(1, fixture.host.groupUndoCount);
        assertEquals(List.of("second"), compensationOrder, "only the unrestored contribution is compensated");
        assertEquals(0, first.get());
        assertEquals(0, second.get());
    }

    /**
     * An envelope contribution that stays unrestored after group undo and compensation must
     * produce a typed recovery failure whose diagnostic names the contribution subtype and
     * target — never a successful rollback.
     */
    @Test
    void unrestoredEnvelopeContributionFailsRecoveryAndNamesTheContribution() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Unrestored envelope"), () -> {
                    fixture.coordinator.mutateEnvelope(new EditorUndoContribution(
                            "envelope.write.broken",
                            "envelope-target-broken",
                            "Broken",
                            (edit, label) -> {},
                            () -> value.set(1),
                            () -> value.get() == 1,
                            () -> {},
                            () -> value.get() == 0,
                            Set.of()));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertEquals(Optional.of("authoring.recovery-failed"), result.diagnosticId());
        assertEquals(1, fixture.host.groupUndoCount);
        assertEquals(1, value.get());
        final String diagnostic = String.valueOf(fixture.host.lastDiagnosticFailure);
        assertTrue(
                diagnostic.contains("envelope.write.broken") && diagnostic.contains("envelope-target-broken"),
                "recovery diagnostic must name the unrestored contribution: " + diagnostic);
    }

    /**
     * A failing {@code undo.group-undo} still aborts the bracket and surfaces a typed recovery
     * failure; unrestored contributions still run their compensation afterward.
     */
    @Test
    void groupUndoFailureStillAbortsAndFailsRecovery() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();
        final List<String> compensationOrder = new ArrayList<>();
        fixture.host.groupUndoFailure = new IllegalStateException("group undo exploded");

        final AuthoringTransactionResult<Void> result = fixture.coordinator.execute(
                fixture.binding, AuthoringTransactionOptions.of("Group undo failure"), () -> {
                    fixture.coordinator.mutateEnvelope(new EditorUndoContribution(
                            "envelope.write.env",
                            "envelope-target-env",
                            "Env",
                            (edit, label) -> {},
                            () -> value.set(1),
                            () -> value.get() == 1,
                            () -> {
                                compensationOrder.add("env");
                                value.set(0);
                            },
                            () -> value.get() == 0,
                            Set.of()));
                    throw new IllegalStateException("callback failed");
                });

        assertEquals(
                AuthoringTransactionOutcome.RECOVERY_FAILED,
                result.outcome(),
                "a failed group undo means uncertain native state: typed failure, not success");
        assertEquals(Optional.of("authoring.recovery-failed"), result.diagnosticId());
        assertEquals(List.of("group-undo", "end:true"), fixture.host.order);
        assertEquals(List.of("env"), compensationOrder);
        assertEquals(0, value.get());
        assertEquals(1, fixture.host.abortCount);
        assertTrue(String.valueOf(fixture.host.lastDiagnosticFailure).contains("group undo exploded"));
    }

    @Test
    void mutateEnvelopeOutsideAmbientScopeRejects() {
        final BindingFixture fixture = new BindingFixture();
        final AtomicInteger value = new AtomicInteger();

        assertThrows(
                IllegalStateException.class,
                () -> fixture.coordinator.mutateEnvelope(envelopeContribution(
                        "env", value, 0, 1, fixture.coordinator, new ArrayList<>(), new ArrayList<>())));
        assertEquals(0, fixture.host.groupUndoCount);
        assertEquals(0, fixture.host.beginCount);
    }

    private static EditorUndoContribution envelopeContribution(
            final String id,
            final AtomicInteger value,
            final int before,
            final int after,
            final EditorAuthoringTransactionCoordinator coordinator,
            final List<Object> admittedEdits,
            final List<String> compensationOrder) {
        return new EditorUndoContribution(
                "envelope.write." + id,
                "envelope-target-" + id,
                "Envelope " + id,
                (edit, label) -> admittedEdits.add(edit),
                () -> value.set(after),
                () -> value.get() == after,
                () -> {
                    compensationOrder.add(id);
                    value.set(before);
                },
                coordinator::ambientGroupUndoApplied,
                EnumSet.of(EditorRefreshRequirement.MODEL_INSTANCES));
    }

    private static EditorUndoContribution contribution(
            final String id,
            final AtomicInteger value,
            final int before,
            final int after,
            final List<Object> admittedEdits,
            final boolean recover) {
        return contribution(id, value, before, after, admittedEdits, recover, new ArrayList<>());
    }

    private static EditorUndoContribution contribution(
            final String id,
            final AtomicInteger value,
            final int before,
            final int after,
            final List<Object> admittedEdits,
            final boolean recover,
            final List<String> compensationOrder) {
        return new EditorUndoContribution(
                "test.write." + id,
                "target-" + id,
                "Set " + id,
                (edit, label) -> admittedEdits.add(edit),
                () -> value.set(after),
                () -> value.get() == after,
                () -> {
                    compensationOrder.add(id);
                    if (recover) value.set(before);
                },
                () -> value.get() == before,
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS));
    }

    private static final class BindingFixture {
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "plugin.test", "document-1", 1, "model-1", 1, Thread.currentThread());
        final FakeHost host = new FakeHost(binding);
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(host);
    }

    private static final class FakeHost implements EditorAuthoringTransactionCoordinator.Host {
        private final EditorAuthoringTransactionCoordinator.Binding binding;
        private final List<HistoryEntry> entries = new ArrayList<>();
        private long revision;
        private String currentLabel = "";
        private int beginCount;
        private int commitCount;
        private int abortCount;
        private int endAttempts;
        private boolean failEnd;
        private Error endError;
        private Error refreshError;
        private Error historyError;
        private int refreshCount;
        private Optional<HistoryEntryDetail> lastSemanticDetail = Optional.empty();
        private Optional<HistoryEntryDetail> preparedDetail = Optional.empty();
        private Optional<HistoryEntryDetail> detailObservedAtEnd = Optional.empty();
        private Optional<String> preparedId = Optional.empty();
        private Optional<HistoryAction> lastSemanticAction = Optional.empty();
        private int entriesPerCommit = 1;
        private int position;
        private int groupUndoCount;
        private Runnable groupUndoAction = () -> {};
        private RuntimeException groupUndoFailure;
        private final List<String> order = new ArrayList<>();
        private Throwable lastDiagnosticFailure;
        private Set<EditorRefreshRequirement> lastRefresh = Set.of();

        FakeHost(final EditorAuthoringTransactionCoordinator.Binding binding) {
            this.binding = binding;
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return binding.documentGeneration() == expected.documentGeneration()
                    && binding.modelGeneration() == expected.modelGeneration()
                    && binding.documentIdentity().equals(expected.documentIdentity())
                    && binding.modelIdentity().equals(expected.modelIdentity())
                    && binding.hostThread() == expected.hostThread();
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return history();
        }

        HistorySnapshot history() {
            if (historyError != null) throw historyError;
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    revision,
                    position,
                    List.copyOf(entries),
                    position > 0,
                    position < entries.size(),
                    "document-binding-1",
                    "manager-binding-1");
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding expected, final String label) {
            beginCount++;
            currentLabel = label;
            return new Object();
        }

        @Override
        public Optional<String> prepareHistoryMetadata(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final Object edit,
                final String transactionId,
                final HistoryEntryDetail detail,
                final Optional<HistoryAction> action) {
            preparedDetail = Optional.of(detail);
            return preparedId;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit, final boolean abort) {
            endAttempts++;
            order.add("end:" + abort);
            detailObservedAtEnd = preparedDetail;
            if (endError != null) throw endError;
            if (failEnd) throw new IllegalStateException("native end uncertain");
            if (abort) {
                abortCount++;
                return;
            }
            commitCount++;
            // A native commit truncates the redo tail before pushing the new entry.
            entries.subList(position, entries.size()).clear();
            for (int index = 0; index < entriesPerCommit; index++) {
                entries.add(new HistoryEntry(entries.size(), currentLabel, true));
            }
            position = entries.size();
            revision++;
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {
            groupUndoCount++;
            order.add("group-undo");
            if (groupUndoFailure != null) throw groupUndoFailure;
            groupUndoAction.run();
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final Set<EditorRefreshRequirement> requirements) {
            refreshCount++;
            if (refreshError != null) throw refreshError;
            lastRefresh = Set.copyOf(requirements);
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            if (after.entries().size() != before.entries().size() + 1) return Optional.empty();
            return Optional.of("history-entry-" + after.entries().size());
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label,
                final HistoryEntryDetail detail,
                final Optional<HistoryAction> action) {
            lastSemanticDetail = Optional.of(detail);
            lastSemanticAction = action;
            return committedHistoryEntryId(expected, before, after, transactionId, label);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            lastDiagnosticFailure = failure;
            return code;
        }
    }

    @Test
    void batchStoredSourceWritesNormalPathRunsCallbackAndDeferredEvaluation() {
        final var f = new BindingFixture();
        final var callbackRan = new AtomicBoolean();
        final var evaluationRan = new AtomicBoolean();
        final var source = new Object();
        final var initialIndex = new Object();
        final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("batch normal"), () -> {
            f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                callbackRan.set(true);
                f.coordinator.sourceBatchMeshIndex(source, Object.class, () -> initialIndex);
                assertSame(initialIndex, f.coordinator.sourceBatchMeshIndex(source, Object.class, Object::new));
                f.coordinator.evaluateStoredSource(f.binding, source, () -> evaluationRan.set(true));
                assertFalse(evaluationRan.get(), "Deferred evaluation must not run before batch ends");
            });
            assertTrue(evaluationRan.get(), "Deferred evaluation must run when batch ends");
            f.coordinator.batchStoredSourceWrites(
                    f.binding,
                    () -> assertNotEquals(
                            initialIndex, f.coordinator.sourceBatchMeshIndex(source, Object.class, Object::new)));
            return "ok";
        });
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertTrue(callbackRan.get());
        assertTrue(evaluationRan.get());
        assertFalse(f.coordinator.ambientScopeActive());

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void batchStoredSourceWritesDualFailurePrioritizesEvaluationOomOverCallbackException() {
        final var f = new BindingFixture();
        final var callbackException = new IllegalStateException("callback failed");
        final var evaluationError = new OutOfMemoryError("synthetic OOM during deferred evaluation");
        final var source = new Object();

        final Error thrown = assertThrows(OutOfMemoryError.class, () -> {
            f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("batch dual failure OOM"), () -> {
                f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                    f.coordinator.evaluateStoredSource(f.binding, source, () -> {
                        throw evaluationError;
                    });
                    throw callbackException;
                });
                return null;
            });
        });

        assertSame(evaluationError, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(callbackException, thrown.getSuppressed()[0]);
        assertFalse(f.coordinator.ambientScopeActive(), "Ambient transaction must be cleaned up");

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void batchStoredSourceWritesDualFailurePrioritizesEvaluationAssertionErrorOverCallbackException() {
        final var f = new BindingFixture();
        final var callbackException = new IllegalStateException("callback failed");
        final var evaluationError = new AssertionError("assertion failed during deferred evaluation");
        final var source = new Object();

        final Error thrown = assertThrows(AssertionError.class, () -> {
            f.coordinator.execute(
                    f.binding, AuthoringTransactionOptions.of("batch dual failure AssertionError"), () -> {
                        f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                            f.coordinator.evaluateStoredSource(f.binding, source, () -> {
                                throw evaluationError;
                            });
                            throw callbackException;
                        });
                        return null;
                    });
        });

        assertSame(evaluationError, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(callbackException, thrown.getSuppressed()[0]);
        assertFalse(f.coordinator.ambientScopeActive(), "Ambient transaction must be cleaned up");

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void batchStoredSourceWritesDualFailurePrioritizesFatalCallbackOverOrdinaryEvaluationFailure() {
        final var f = new BindingFixture();
        final var callbackOom = new OutOfMemoryError("callback fatal OOM");
        final var evaluationException = new IllegalStateException("evaluation runtime failure");
        final var source = new Object();

        final Error thrown = assertThrows(OutOfMemoryError.class, () -> {
            f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("fatal callback + ordinary eval"), () -> {
                f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                    f.coordinator.evaluateStoredSource(f.binding, source, () -> {
                        throw evaluationException;
                    });
                    throw callbackOom;
                });
                return null;
            });
        });

        assertSame(callbackOom, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(evaluationException, thrown.getSuppressed()[0]);
        assertFalse(f.coordinator.ambientScopeActive(), "Ambient transaction must be cleaned up");

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void batchStoredSourceWritesSelfSameThrowableDoesNotCauseSelfSuppression() {
        final var f = new BindingFixture();
        final var sharedException = new IllegalStateException("same exception instance");
        final var source = new Object();

        final var result =
                f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("self same throwable"), () -> {
                    f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                        f.coordinator.evaluateStoredSource(f.binding, source, () -> {
                            throw sharedException;
                        });
                        throw sharedException;
                    });
                    return null;
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(0, sharedException.getSuppressed().length);
        assertFalse(f.coordinator.ambientScopeActive());

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void batchStoredSourceWritesCallbackExceptionOnlyRollsBackNormally() {
        final var f = new BindingFixture();
        final var callbackException = new IllegalStateException("callback failure only");
        final var source = new Object();
        final var evaluationRan = new AtomicBoolean();

        final var result = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("callback failure"), () -> {
            f.coordinator.batchStoredSourceWrites(f.binding, () -> {
                f.coordinator.evaluateStoredSource(f.binding, source, () -> evaluationRan.set(true));
                throw callbackException;
            });
            return null;
        });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertTrue(evaluationRan.get(), "Deferred evaluation must run when batch ends even if callback fails");
        assertFalse(f.coordinator.ambientScopeActive());

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void recoverPrioritizesFatalRecoveryErrorOverNonFatalCallbackError() {
        final var f = new BindingFixture();
        final var callbackAssertion = new AssertionError("callback non-fatal assertion error");
        final var recoveryOom = new OutOfMemoryError("recovery fatal OOM");

        final Error thrown = assertThrows(OutOfMemoryError.class, () -> {
            f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("fatal recovery"), () -> {
                f.coordinator.mutate(
                        f.binding,
                        new EditorUndoContribution(
                                "failing-compensation",
                                "target",
                                "Label",
                                (edit, label) -> {},
                                () -> {},
                                () -> true,
                                () -> {
                                    throw recoveryOom;
                                },
                                () -> false,
                                Set.of()));
                throw callbackAssertion;
            });
        });

        assertSame(recoveryOom, thrown, "Fatal recovery error must take priority over non-fatal callback Error");
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(callbackAssertion, thrown.getSuppressed()[0]);
        assertFalse(f.coordinator.ambientScopeActive());

        final var next = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("next root"), () -> "next");
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, next.outcome());
    }

    @Test
    void executeDryRunEvaluatesMutatedStateReturnsValueAndUnconditionallyRollsBack() {
        final var f = new BindingFixture();
        final var value = new AtomicInteger(10);
        final var historyBefore = f.host.history(f.binding);

        final var result =
                f.coordinator.executeDryRun(f.binding, AuthoringTransactionOptions.of("Dry-run preview"), () -> {
                    f.coordinator.mutate(
                            f.binding,
                            new EditorUndoContribution(
                                    "step-1",
                                    "target",
                                    "Set 42",
                                    (edit, label) -> {},
                                    () -> value.set(42),
                                    () -> value.get() == 42,
                                    () -> value.set(10),
                                    () -> value.get() == 10,
                                    Set.of()));
                    assertEquals(42, value.get(), "work callback must observe mutated state");
                    return "evaluated:" + value.get();
                });

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertTrue(result.successful());
        assertEquals(Optional.of("evaluated:42"), result.value());
        assertEquals(10, value.get(), "dry-run must unconditionally roll back state");
        assertEquals(0, f.host.commitCount, "dry-run must never commit an Undo entry");
        assertEquals(1, f.host.abortCount, "dry-run must abort the edit scope");
        assertEquals(0, f.host.groupUndoCount, "pure coordinator contributions use compensation-only rollback");
        assertEquals(historyBefore, f.host.history(f.binding), "dry-run must leave HistorySnapshot identical");
        assertEquals(historyBefore, result.receipt().orElseThrow().historyBefore());
        assertEquals(historyBefore, result.receipt().orElseThrow().historyAfter());
        assertFalse(f.coordinator.ambientScopeActive());
    }

    @Test
    void executeDryRunWithEnvelopeContributionUndoesEditGroupAndAborts() {
        final var f = new BindingFixture();
        final var value = new AtomicInteger(10);
        f.host.groupUndoAction = () -> value.set(10);
        final var historyBefore = f.host.history(f.binding);

        final var result =
                f.coordinator.executeDryRun(f.binding, AuthoringTransactionOptions.of("Envelope dry-run"), () -> {
                    f.coordinator.mutateEnvelope(envelopeContribution(
                            "env-dry-run", value, 10, 77, f.coordinator, new ArrayList<>(), new ArrayList<>()));
                    return value.get();
                });

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertTrue(result.successful());
        assertEquals(Optional.of(77), result.value());
        assertEquals(10, value.get(), "group undo must restore envelope mutation");
        assertEquals(0, f.host.commitCount);
        assertEquals(1, f.host.groupUndoCount, "envelope contribution must trigger undoEditGroup during dry-run");
        assertEquals(List.of("group-undo", "end:true"), f.host.order);
        assertEquals(1, f.host.abortCount);
        assertEquals(historyBefore, f.host.history(f.binding));
        assertFalse(f.coordinator.ambientScopeActive());
    }

    @Test
    void executeDryRunRollsBackCleanlyWhenCallbackThrows() {
        final var f = new BindingFixture();
        final var value = new AtomicInteger(5);
        final var historyBefore = f.host.history(f.binding);

        final var result =
                f.coordinator.executeDryRun(f.binding, AuthoringTransactionOptions.of("Dry-run fail"), () -> {
                    f.coordinator.mutate(
                            f.binding,
                            new EditorUndoContribution(
                                    "step-1",
                                    "target",
                                    "Set 99",
                                    (edit, label) -> {},
                                    () -> value.set(99),
                                    () -> value.get() == 99,
                                    () -> value.set(5),
                                    () -> value.get() == 5,
                                    Set.of()));
                    throw new IllegalStateException("dry-run read failed");
                });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertFalse(result.successful());
        assertEquals(5, value.get());
        assertEquals(0, f.host.commitCount);
        assertEquals(1, f.host.abortCount);
        assertEquals(historyBefore, f.host.history(f.binding));
        assertFalse(f.coordinator.ambientScopeActive());
    }

    @Test
    void executeDryRunReturnsRecoveryFailedWhenCompensationFailsOrHistoryDrifts() {
        final var f = new BindingFixture();
        final var result =
                f.coordinator.executeDryRun(f.binding, AuthoringTransactionOptions.of("Dry-run unrecovered"), () -> {
                    f.coordinator.mutate(
                            f.binding,
                            new EditorUndoContribution(
                                    "unrecoverable",
                                    "target",
                                    "Break",
                                    (edit, label) -> {},
                                    () -> {},
                                    () -> true,
                                    () -> {},
                                    () -> false,
                                    Set.of()));
                    return "bad";
                });

        assertEquals(AuthoringTransactionOutcome.RECOVERY_FAILED, result.outcome());
        assertFalse(result.successful());
        assertEquals(Optional.empty(), result.value());
        assertFalse(f.coordinator.ambientScopeActive());
    }

    @Test
    void executeDryRunRejectsNestedDryRunInsideActiveTransaction() {
        final var f = new BindingFixture();
        final var outer = f.coordinator.execute(f.binding, AuthoringTransactionOptions.of("Outer"), () -> {
            final var nested =
                    f.coordinator.executeDryRun(f.binding, AuthoringTransactionOptions.of("Nested dry-run"), () -> "x");
            assertEquals(AuthoringTransactionOutcome.REJECTED_SCOPE, nested.outcome());
            return "outer-ok";
        });
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, outer.outcome());
        assertEquals(Optional.of("outer-ok"), outer.value());
    }
}
