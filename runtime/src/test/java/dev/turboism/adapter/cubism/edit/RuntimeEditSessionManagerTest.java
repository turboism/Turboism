package dev.turboism.adapter.cubism.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.edit.EditCancelledException;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionCloseOutcome;
import dev.turboism.sdk.cubism.edit.EditSessionCloseResult;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditSessionListener;
import dev.turboism.sdk.cubism.edit.EditSessionOptions;
import dev.turboism.sdk.cubism.edit.EditSessionState;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DocumentId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class RuntimeEditSessionManagerTest {

    private static final DocumentId DOCUMENT = new DocumentId("document-1");

    @Test
    void admitsOneSessionAndEngagesTheUiLock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertTrue(session.isOpen());
        assertEquals(EditSessionState.OPEN, session.state());
        assertEquals(DOCUMENT, session.document());
        assertEquals(List.of("history", "beginEdit:ExternalAPI.EditBegin"), fixture.host.calls);
        assertTrue(fixture.lock.engaged);
        assertTrue(fixture.manager.sessionActive());
        assertEquals(List.of("edit-session.open"), fixture.host.dispatchLabels);
    }

    @Test
    void refusesASecondSessionWhileOneIsActive() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.open();

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(1, fixture.host.beginCount);
    }

    @Test
    void releasesTheSessionGateAfterACloseSoANewSessionCanOpen() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession first = fixture.open();
        first.close();

        assertFalse(fixture.manager.sessionActive());
        final EditSession second = fixture.open();
        assertTrue(second.isOpen());
    }

    @Test
    void refusesOpenWhileAnAuthoringTransactionHoldsTheScopeGate() {
        final Fixture fixture = new Fixture();
        fixture.editScopeGate.set(true);

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(0, fixture.host.beginCount);
    }

    @Test
    void refusesOpenWhenTheBindingIsStale() {
        final Fixture fixture = new Fixture();
        fixture.host.current = false;

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(0, fixture.host.beginCount);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void refusesOpenWhenTheHostDoesNotAdmitSessions() {
        final Fixture fixture = new Fixture();
        fixture.host.admitted = false;

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(0, fixture.host.beginCount);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void refusesOpenWhenHistoryIsUnavailable() {
        final Fixture fixture = new Fixture();
        fixture.host.historyOverride = HistorySnapshot.unavailable();

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(0, fixture.host.beginCount);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void abortsTheNativeEditWhenTheUiLockCannotEngage() {
        final Fixture fixture = new Fixture();
        fixture.failLock = true;

        assertThrows(
                EditUnavailableException.class,
                () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
        assertEquals(1, fixture.host.beginCount);
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void pluginCancelRunsTheCompensatingRecoveryByDefault() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(Optional.of(CancelSource.PLUGIN), session.cancelledBy());
        // Compensating path: undo the session group, abort the native edit, verify history,
        // refresh — no revert call.
        assertEquals(1, fixture.host.undoGroupCount);
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertEquals(0, fixture.host.revertCount);
        assertEquals(1, fixture.host.refreshCount);
        assertFalse(fixture.lock.engaged);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void prefersTheVerifiedRevertRecoveryWhenTheCapabilityBinds() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        // Reverting path: the group undo lands as one entry (endEdit cancel=false), then the
        // host revert removes it — the group is never undone in place.
        assertEquals(0, fixture.host.undoGroupCount);
        assertEquals(List.of(Boolean.FALSE), fixture.host.endEditCancelFlags);
        assertEquals(1, fixture.host.revertCount);
        assertEquals(1, fixture.host.refreshCount);
    }

    @Test
    void cancelWithARedoTailPreservesEveryCommittedEntry() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        // The legA3EditModeCancel setup: seven committed entries, cursor at six — one
        // already-undone redo-tail entry must survive the cancel untouched.
        for (int i = 0; i < 7; i++) {
            fixture.host.committedEntries.add(new Object());
        }
        fixture.host.position = 6;
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        // Commit-for-revert would truncate the tail — the recovery must delegate to the
        // compensating sequence (group undo in place + abort) instead of committing.
        assertEquals(0, fixture.host.revertCount);
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertEquals(1, fixture.host.undoGroupCount);
        assertEquals(7, fixture.host.committedEntries.size());
        assertEquals(6, fixture.host.position);
        assertEquals(1, fixture.host.refreshCount);
    }

    @Test
    void cancelWithAnUnreadableHistorySnapshotCompensatesInsteadOfReverting() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final EditSession session = fixture.open();
        fixture.host.failNextHistory = true;

        // The recovery-time history read failed — no proof the cursor is at the tip, so
        // commit-for-revert must not run even though the revert row binds.
        assertEquals(EditSessionCloseOutcome.CANCELLED, session.cancel().outcome());
        assertEquals(0, fixture.host.revertCount);
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
    }

    @Test
    void displacedSessionWithForeignCommitAndRedoTailNeverRevertsPreSessionSlots() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        for (int i = 0; i < 7; i++) {
            fixture.host.committedEntries.add(new Object());
        }
        fixture.host.position = 6;
        final EditSession session = fixture.open();
        // A foreign edit displaced the session group and committed — the commit already
        // truncated the redo tail, so index 6 now holds the foreign entry.
        fixture.host.committedEntries.subList(6, 7).clear();
        fixture.host.committedEntries.add(new Object());
        fixture.host.position = 7;
        fixture.host.currentGroup = null;

        final EditSessionCloseResult result = session.cancel();

        // The foreign entry occupies a pre-session slot — revert() must not pop it; the
        // cursor move leaves the residual entry difference as a typed recovery failure.
        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertEquals(0, fixture.host.revertCount);
        assertEquals(List.of(6), fixture.host.cursorMoves);
        assertEquals(7, fixture.host.committedEntries.size());
        assertEquals(6, fixture.host.position);
    }

    @Test
    void displacedSessionWithRedoTailAndOpenForeignGroupPreservesHistory() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        for (int i = 0; i < 7; i++) {
            fixture.host.committedEntries.add(new Object());
        }
        fixture.host.position = 6;
        final EditSession session = fixture.open();
        // A foreign edit displaced the session group but never committed — the redo
        // tail survives and the snapshot stays equal to the pre-session one.
        fixture.host.currentGroup = new Object();

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.CANCELLED, result.outcome());
        assertEquals(0, fixture.host.revertCount);
        assertEquals(7, fixture.host.committedEntries.size());
        assertEquals(6, fixture.host.position);
    }

    @Test
    void diagnosticIdKeepsTheFailureClassAndSummaryInRuntimeLogs() {
        final List<String> records = new ArrayList<>();
        // Records emitted before a sink is installed are buffered and replayed to the
        // next installer; drop them so this assertion counts only the live warning.
        RuntimeDiagnostics.clear();
        RuntimeDiagnostics.install(
                (level, component, message, failure) -> records.add(level + "|" + component + "|" + message));
        try {
            final VerifiedEditorEditSessionHost verifiedHost = new VerifiedEditorEditSessionHost(
                    TestVerifiedResolvers.create(
                            "5.3.02",
                            "adapter.test",
                            Set.of("cubism.test"),
                            List.of(StaticSelector.method(
                                    "cubism.test.member",
                                    "java/lang/Object",
                                    "toString",
                                    "()Ljava/lang/String;",
                                    StaticSelector.ACCESS_PUBLIC)),
                            RuntimeEditSessionManagerTest.class.getClassLoader()),
                    () -> null,
                    () -> 0L);

            final String id = verifiedHost.diagnosticId(
                    "cubism.edit.cancel-failed",
                    new EditUnavailableException(
                            "cubism.edit.recovery-failed",
                            "Cubism edit session recovery left the Undo history changed"));

            assertEquals("cubism.edit.cancel-failed", id);
            assertEquals(1, records.size());
            assertTrue(records.get(0).startsWith("WARN|edit-session|cubism.edit.cancel-failed"));
            assertTrue(records.get(0).contains("EditUnavailableException"));
            assertTrue(records.get(0).contains("left the Undo history changed"));
        } finally {
            RuntimeDiagnostics.clear();
        }
    }

    @Test
    void alwaysCompensatingSelectorNeverCallsRevert() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        final RuntimeEditSessionManager alwaysCompensating = new RuntimeEditSessionManager(
                fixture.host, fixture.editScopeGate, fixture.lockFactory, EditSessionRecoveries.ALWAYS_COMPENSATING);
        final EditSession session =
                alwaysCompensating.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults());

        session.cancel();

        assertEquals(1, fixture.host.undoGroupCount);
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertEquals(0, fixture.host.revertCount);
    }

    @Test
    void reportsAFailedCloseWhenRecoveryCannotVerifyTheRestore() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        fixture.host.historyChangedOnRecovery = true;

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertTrue(result.diagnosticId().isPresent());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void reportsAFailedCloseWhenRevertThrows() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.revertVerified = true;
        fixture.host.failRevert = true;
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.cancel();

        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertEquals(EditSessionState.CANCELLED, session.state());
    }

    @Test
    void reportsAFailedCloseWhenTheGroupUndoThrows() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.failUndoGroup = true;
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.cancel();

        // The failed restore still reaches the terminal state, and the native edit bracket is
        // still aborted so the host does not stay inside the session's edit mode.
        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(List.of(Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void closeCommitsTheEditAndReleasesTheUiLock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        final EditSessionCloseResult result = session.close();

        assertEquals(EditSessionCloseOutcome.COMMITTED, result.outcome());
        assertEquals(EditSessionState.CLOSED, session.state());
        assertEquals(List.of(Boolean.FALSE), fixture.host.endEditCancelFlags);
        assertEquals(1, fixture.host.refreshCount);
        assertFalse(fixture.lock.engaged);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void closeKeepsTheCommitOutcomeWhenDisengageFailsAndRecordsTheDiagnostic() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        fixture.lock.disengageFailure = new IllegalStateException("disengage failed");

        final EditSessionCloseResult result = session.close();

        assertEquals(EditSessionCloseOutcome.COMMITTED, result.outcome());
        assertEquals(EditSessionState.CLOSED, session.state());
        assertFalse(fixture.lock.engaged);
        assertFalse(fixture.editScopeGate.get());
        assertEquals(
                List.of("cubism.edit.ui-lock|java.lang.IllegalStateException: disengage failed"),
                fixture.host.diagnosticRequests);
    }

    @Test
    void closeFailureAbortsTheEditAndReportsFailure() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        fixture.host.failNextEndEdit = true;

        final EditSessionCloseResult result = session.close();

        assertEquals(EditSessionCloseOutcome.FAILED, result.outcome());
        // The commit attempt (false) followed by the abort attempt (true).
        assertEquals(List.of(Boolean.FALSE, Boolean.TRUE), fixture.host.endEditCancelFlags);
        assertEquals(EditSessionState.CLOSED, session.state());
        assertFalse(fixture.lock.engaged);
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void workAfterCancelFailsAsCancelled() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        session.cancel();

        final EditCancelledException cancelled = assertThrows(EditCancelledException.class, () -> session.log("late"));
        assertEquals(CancelSource.PLUGIN, cancelled.source());
        assertThrows(EditCancelledException.class, () -> session.progress(0.5));
        assertThrows(EditCancelledException.class, session::cancel);
        assertThrows(EditCancelledException.class, session::close);
        assertThrows(EditCancelledException.class, () -> session.parameterKeys().addParameterKey(null));
    }

    @Test
    void workAfterCloseFailsAsUnavailable() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        session.close();

        assertThrows(EditUnavailableException.class, () -> session.log("late"));
        assertThrows(EditUnavailableException.class, session::cancel);
        assertThrows(EditUnavailableException.class, session::close);
    }

    @Test
    void cancelButtonOnTheDialogCancelsAsUserAndNotifiesTheListener() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final AtomicReference<CancelSource> notified = new AtomicReference<>();
        final EditSessionListener listener = (session, source) -> notified.set(source);
        final EditSession session = fixture.manager.open(
                fixture.host.binding, DOCUMENT, EditSessionOptions.defaults().withUndoCancelListener(listener));

        fixture.lock.context.cancelRequest().run();

        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(Optional.of(CancelSource.USER), session.cancelledBy());
        assertEquals(CancelSource.USER, notified.get());
        assertEquals(1, fixture.host.endEditCancelFlags.size());
    }

    @Test
    void pluginCancelDoesNotFireTheUndoCancelListener() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final AtomicReference<CancelSource> notified = new AtomicReference<>();
        final EditSession session = fixture.manager.open(
                fixture.host.binding,
                DOCUMENT,
                EditSessionOptions.defaults().withUndoCancelListener((cancelled, source) -> notified.set(source)));

        session.cancel();

        assertEquals(Optional.of(CancelSource.PLUGIN), session.cancelledBy());
        assertNull(notified.get());
    }

    @Test
    void forceCancelForCancelsOnlyTheOwningPluginsSession() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        fixture.manager.forceCancelFor("plugin.other", CancelSource.HOST);
        assertTrue(session.isOpen());

        fixture.manager.forceCancelFor("plugin.test", CancelSource.HOST);
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(Optional.of(CancelSource.HOST), session.cancelledBy());
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void staleBindingForceCancelsAndThenReportsCancelled() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        fixture.host.current = false;

        final EditCancelledException cancelled = assertThrows(EditCancelledException.class, () -> session.log("work"));
        assertEquals(CancelSource.HOST, cancelled.source());
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertFalse(fixture.editScopeGate.get());
    }

    @Test
    void staleSessionCancelFromSdkStillReportsCancelled() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();
        fixture.host.current = false;

        final EditCancelledException cancelled = assertThrows(EditCancelledException.class, session::cancel);
        assertEquals(CancelSource.HOST, cancelled.source());
        assertEquals(EditSessionState.CANCELLED, session.state());
    }

    @Test
    void logAndProgressReachTheUiLock() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        session.log("hello");
        session.progress(0.4);

        assertEquals(List.of("hello"), fixture.lock.logs);
        assertEquals(List.of(0.4), fixture.lock.progressValues);
    }

    @Test
    void openSessionReportsUnavailableOperationFamilies() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        // Phase 2: families are gated but still unavailable — a typed failure, never NPE.
        assertThrows(EditUnavailableException.class, () -> session.selection().selectedObjects());
        assertNotNull(session.parameterStructure());
        assertNotNull(session.selection());
        assertNotNull(session.partObjects());
        assertNotNull(session.deformers());
    }

    @Test
    void transactionIsRejectedWhileASessionHoldsTheScopeGate() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(
                new FakeCoordinatorHost(fixture.host.binding), fixture.editScopeGate);
        fixture.open();

        final var result = coordinator.execute(
                fixture.host.binding,
                dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("t"),
                () -> null);

        assertEquals(dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.REJECTED_SCOPE, result.outcome());
    }

    @Test
    void sessionIsRejectedWhileATransactionHoldsTheScopeGate() {
        final Fixture fixture = new Fixture();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(
                new FakeCoordinatorHost(fixture.host.binding), fixture.editScopeGate);

        coordinator.execute(
                fixture.host.binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("t"), () -> {
                    assertThrows(
                            EditUnavailableException.class,
                            () -> fixture.manager.open(fixture.host.binding, DOCUMENT, EditSessionOptions.defaults()));
                    assertEquals(0, fixture.host.beginCount);
                    return null;
                });
    }

    @Test
    void allHostWorkRunsInsideDispatch() throws EditSessionException {
        final Fixture fixture = new Fixture();
        fixture.host.failOutsideDispatch = true;

        final EditSession session = fixture.open();
        session.log("x");
        session.cancel();

        assertEquals(EditSessionState.CANCELLED, session.state());
    }

    private static final class Fixture {
        final AtomicBoolean editScopeGate = new AtomicBoolean();
        final FakeEditSessionHost host = new FakeEditSessionHost();
        final RecordingUiLock lock = new RecordingUiLock();
        final EditSessionUiLockFactory lockFactory = context -> {
            lock.context = context;
            return lock;
        };
        boolean failLock;
        final RuntimeEditSessionManager manager = new RuntimeEditSessionManager(
                host,
                editScopeGate,
                context -> {
                    if (failLock) {
                        throw new IllegalStateException("no dialogs");
                    }
                    return lockFactory.create(context);
                },
                EditSessionRecoveries.PREFER_REVERT_WHEN_VERIFIED);

        EditSession open() throws EditSessionException {
            return manager.open(host.binding, DOCUMENT, EditSessionOptions.defaults());
        }
    }

    /** Recording UI lock; the cancel request is reachable through {@code context}. */
    private static final class RecordingUiLock implements EditSessionUiLock {
        EditSessionUiLockContext context;
        boolean engaged;
        RuntimeException disengageFailure;
        final List<String> logs = new ArrayList<>();
        final List<Double> progressValues = new ArrayList<>();

        @Override
        public void engage(final boolean silent) {
            engaged = true;
        }

        @Override
        public void log(final String message) {
            logs.add(message);
        }

        @Override
        public void progress(final double value) {
            progressValues.add(value);
        }

        @Override
        public void disengage() {
            engaged = false;
            if (disengageFailure != null) {
                throw disengageFailure;
            }
        }
    }

    /**
     * Fake session host: every native member records its invocation and asserts it was reached
     * through {@link #dispatch}, standing in for host-thread confinement.
     */
    private static final class FakeEditSessionHost implements EditorEditSessionHost {
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "plugin.test", "document-1", 1, "model-1", 1, Thread.currentThread());
        final List<String> calls = new ArrayList<>();
        final List<String> diagnosticRequests = new ArrayList<>();
        final List<String> dispatchLabels = new ArrayList<>();
        final List<Boolean> endEditCancelFlags = new ArrayList<>();
        final List<Integer> cursorMoves = new ArrayList<>();
        final List<Object> committedEntries = new ArrayList<>();
        final Object editToken = new Object();
        Object currentGroup;
        int position;
        HistorySnapshot historyOverride;
        boolean current = true;
        boolean admitted = true;
        boolean revertVerified;
        boolean failOutsideDispatch;
        boolean failRevert;
        boolean failNextHistory;
        boolean failUndoGroup;
        boolean failNextEndEdit;
        boolean historyChangedOnRecovery;
        int beginCount;
        int revertCount;
        int undoGroupCount;
        int refreshCount;
        private int dispatchDepth;

        @Override
        public Optional<EditorAuthoringTransactionCoordinator.Binding> currentBinding(final String pluginId) {
            return Optional.of(binding);
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return current;
        }

        @Override
        public boolean admits(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return admitted;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding expected) {
            onHost("history");
            if (failNextHistory) {
                failNextHistory = false;
                throw new IllegalStateException("history read failed");
            }
            if (historyChangedOnRecovery) {
                return new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 9, 0, List.of(), false, false);
            }
            if (historyOverride != null) {
                return historyOverride;
            }
            final List<HistoryEntry> rows = new ArrayList<>();
            for (int i = 0; i < committedEntries.size(); i++) {
                // Labels carry the entry's identity: a foreign entry occupying a
                // pre-session slot must not compare equal to the entry it replaced.
                rows.add(new HistoryEntry(i, "entry-" + System.identityHashCode(committedEntries.get(i)), true));
            }
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    7,
                    position,
                    rows,
                    position > 0,
                    position < committedEntries.size());
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding expected, final String label) {
            onHost("beginEdit:" + label);
            beginCount++;
            currentGroup = editToken;
            return editToken;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit, final boolean cancel) {
            onHost("endEdit:" + cancel);
            endEditCancelFlags.add(cancel);
            if (failNextEndEdit) {
                failNextEndEdit = false;
                throw new IllegalStateException("endEdit failed");
            }
            if (!cancel && currentGroup != null) {
                // A native commit truncates the redo tail before pushing the new entry.
                committedEntries.subList(position, committedEntries.size()).clear();
                committedEntries.add(currentGroup);
                position = committedEntries.size();
            }
            currentGroup = null;
        }

        @Override
        public Object currentEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected) {
            onHost("currentEditGroup");
            return currentGroup;
        }

        @Override
        public void undoGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object group) {
            onHost("undoGroup");
            undoGroupCount++;
        }

        @Override
        public void undoRedoTo(final EditorAuthoringTransactionCoordinator.Binding expected, final int target) {
            onHost("undoRedoTo:" + target);
            cursorMoves.add(target);
            position = Math.min(target, committedEntries.size());
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {
            onHost("undoEditGroup");
            undoGroupCount++;
            if (failUndoGroup) {
                throw new IllegalStateException("group undo failed");
            }
        }

        @Override
        public boolean undoRevertVerified(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return revertVerified;
        }

        @Override
        public void revert(final EditorAuthoringTransactionCoordinator.Binding expected) {
            onHost("revert");
            revertCount++;
            if (failRevert) {
                throw new IllegalStateException("revert failed");
            }
            if (position > 0) {
                // CUndoManager.revert pops the entry at the cursor and truncates the tail.
                committedEntries.subList(position - 1, committedEntries.size()).clear();
                position--;
            }
        }

        @Override
        public Optional<Object> mainWindow(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return Optional.of(new Object());
        }

        @Override
        public void refreshAfterSession(final EditorAuthoringTransactionCoordinator.Binding expected) {
            onHost("refresh");
            refreshCount++;
        }

        @Override
        public <T> T dispatch(final String label, final HostTask<T> task) throws EditSessionException {
            dispatchLabels.add(label);
            dispatchDepth++;
            try {
                return task.run();
            } finally {
                dispatchDepth--;
            }
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            diagnosticRequests.add(code + "|" + failure);
            return code + ":fake";
        }

        private void onHost(final String call) {
            if (failOutsideDispatch && dispatchDepth == 0) {
                throw new IllegalStateException("host member reached outside dispatch: " + call);
            }
            calls.add(call);
        }
    }

    @Test
    void lifecycleEventsEmitBeforeOnAfterForOpenCommitAndPluginCancel() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        fixture.manager.attachEventBroker(broker);
        final var owner = broker.admit("observer.edit");
        owner.activate();
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final List<EditSessionLifecycleEvent> events = new CopyOnWriteArrayList<>();
        bus.subscribe(EditSessionLifecycleEvent.class, events::add);

        final EditSession first = fixture.open();
        first.close();

        final EditSession second = fixture.open();
        second.cancel();

        final List<String> phases = events.stream()
                .filter(e -> !(e instanceof EditSessionLifecycleEvent.BeforeVeto))
                .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                        + (e instanceof EditSessionLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                .toList();
        assertEquals(
                List.of(
                        "Before:OPEN",
                        "On:OPEN",
                        "After:OPEN:true",
                        "Before:COMMIT",
                        "On:COMMIT",
                        "After:COMMIT:true",
                        "Before:OPEN",
                        "On:OPEN",
                        "After:OPEN:true",
                        "Before:CANCEL",
                        "On:CANCEL",
                        "After:CANCEL:true"),
                phases);
        for (final EditSessionLifecycleEvent e : events) {
            assertEquals(DOCUMENT, e.document());
            assertEquals("plugin.test", e.pluginId());
        }
    }

    @Test
    void beforeVetoAbortsOpenCommitAndPluginCancelButNeverBlocksUserOrForceCancel() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        fixture.manager.attachEventBroker(broker);
        final var owner = broker.admit("interceptor.edit");
        owner.activate();
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

        final AtomicReference<EditSessionLifecycleEvent.Kind> kindToVeto =
                new AtomicReference<>(EditSessionLifecycleEvent.Kind.OPEN);
        final AtomicInteger vetoCalls = new AtomicInteger();
        final List<EditSessionLifecycleEvent> observed = new CopyOnWriteArrayList<>();
        bus.subscribe(EditSessionLifecycleEvent.BeforeVeto.class, event -> {
            vetoCalls.incrementAndGet();
            if (event.kind() == kindToVeto.get()) {
                event.cancel("blocked-" + event.kind());
            }
        });
        bus.subscribe(EditSessionLifecycleEvent.class, event -> {
            if (!(event instanceof EditSessionLifecycleEvent.BeforeVeto)) {
                observed.add(event);
            }
        });

        // Veto OPEN: no host edit, no UI lock, no Before/On/After published.
        assertThrows(EditUnavailableException.class, fixture::open);
        assertEquals(0, fixture.host.beginCount);
        assertFalse(fixture.lock.engaged);
        assertFalse(fixture.editScopeGate.get());
        assertTrue(observed.isEmpty());

        // Allow OPEN, veto COMMIT.
        kindToVeto.set(EditSessionLifecycleEvent.Kind.COMMIT);
        final EditSession session = fixture.open();
        observed.clear();
        assertThrows(EditUnavailableException.class, session::close);
        assertTrue(session.isOpen());
        assertTrue(observed.isEmpty());

        // Veto plugin CANCEL.
        kindToVeto.set(EditSessionLifecycleEvent.Kind.CANCEL);
        assertThrows(EditUnavailableException.class, session::cancel);
        assertTrue(session.isOpen());
        assertTrue(observed.isEmpty());

        // Force cancel must NEVER consult BeforeVeto.
        final int vetoesBeforeForce = vetoCalls.get();
        fixture.manager.forceCancelFor("plugin.test", CancelSource.HOST);
        assertEquals(vetoesBeforeForce, vetoCalls.get(), "forceCancel must never publish BeforeVeto");
        assertEquals(EditSessionState.CANCELLED, session.state());
        assertEquals(
                List.of("Before:FORCE_CANCEL", "On:FORCE_CANCEL", "After:FORCE_CANCEL:true"),
                observed.stream()
                        .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                + (e instanceof EditSessionLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                        .toList());

        // User cancel via UI lock must NEVER consult BeforeVeto.
        kindToVeto.set(null);
        final EditSession second = fixture.open();
        observed.clear();
        final int vetoesBeforeUser = vetoCalls.get();
        kindToVeto.set(EditSessionLifecycleEvent.Kind.CANCEL);
        fixture.lock.context.cancelRequest().run();
        assertEquals(vetoesBeforeUser, vetoCalls.get(), "user cancel must never publish BeforeVeto");
        assertEquals(EditSessionState.CANCELLED, second.state());
        assertEquals(
                List.of("Before:CANCEL", "On:CANCEL", "After:CANCEL:true"),
                observed.stream()
                        .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                + (e instanceof EditSessionLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                        .toList());
    }

    @Test
    void openAndCommitFailuresEmitPairedBeforeAndFailedAfterAndIsolateObserverFaults() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        fixture.manager.attachEventBroker(broker);
        final var owner = broker.admit("observer.faulty");
        owner.activate();
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final List<EditSessionLifecycleEvent> observed = new CopyOnWriteArrayList<>();
        bus.subscribe(EditSessionLifecycleEvent.Before.class, event -> {
            // Re-entrant query on manager must not deadlock.
            fixture.manager.sessionActive();
            observed.add(event);
            throw new RuntimeException("boom in observer");
        });
        bus.subscribe(EditSessionLifecycleEvent.On.class, observed::add);
        bus.subscribe(EditSessionLifecycleEvent.After.class, observed::add);

        // Open blocked by editScopeGate -> Before + After(false).
        fixture.editScopeGate.set(true);
        assertThrows(EditUnavailableException.class, fixture::open);
        assertEquals(
                List.of("Before:OPEN", "After:OPEN:false"),
                observed.stream()
                        .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                + (e instanceof EditSessionLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                        .toList());

        // Open succeeds despite throwing Before observer, then commit fails -> Before + After(false).
        fixture.editScopeGate.set(false);
        observed.clear();
        final EditSession session = fixture.open();
        observed.clear();
        fixture.host.failNextEndEdit = true;
        final EditSessionCloseResult failedClose = session.close();
        assertEquals(EditSessionCloseOutcome.FAILED, failedClose.outcome());
        assertEquals(
                List.of("Before:COMMIT", "After:COMMIT:false"),
                observed.stream()
                        .map(e -> e.getClass().getSimpleName() + ":" + e.kind()
                                + (e instanceof EditSessionLifecycleEvent.After a ? ":" + a.succeeded() : ""))
                        .toList());
    }

    @Test
    void asyncBrokerIsolatesSlowAndThrowingUndoCancelListenerAndReleasesGateFirst() throws Exception {
        final Fixture fixture = new Fixture();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, failures::add, java.time.Duration.ofMillis(10));
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.test");
        owner.activate();
        fixture.manager.attachEventBroker(broker);

        final java.util.concurrent.CountDownLatch listenerEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseListener = new java.util.concurrent.CountDownLatch(1);
        final AtomicBoolean gateWasFalseInsideListener = new AtomicBoolean();
        final AtomicReference<CancelSource> deliveredSource = new AtomicReference<>();

        try {
            final EditSession session = fixture.manager.open(
                    fixture.host.binding,
                    DOCUMENT,
                    EditSessionOptions.defaults().withUndoCancelListener((cancelled, source) -> {
                        gateWasFalseInsideListener.set(!fixture.editScopeGate.get());
                        deliveredSource.set(source);
                        listenerEntered.countDown();
                        try {
                            releaseListener.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        throw new RuntimeException("undo cancel listener boom");
                    }),
                    owner.key());

            fixture.lock.context.cancelRequest().run();

            // Host cancel must return immediately without waiting for the blocked listener, and editScopeGate is free.
            assertFalse(fixture.editScopeGate.get(), "editScopeGate must be released before undo-cancel delivery");
            assertEquals(EditSessionState.CANCELLED, session.state());
            assertTrue(
                    listenerEntered.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "undo-cancel listener must run asynchronously on broker");
            assertTrue(gateWasFalseInsideListener.get(), "editScopeGate must already be false when listener runs");
            assertEquals(CancelSource.USER, deliveredSource.get());

            releaseListener.countDown();
            dev.turboism.test.concurrent.Await.condition(
                    "throwing undo-cancel listener must be recorded in subscriberFailureSink with exact owner",
                    () -> failures.stream()
                            .anyMatch(f -> owner.key().equals(f.owner())
                                    && EditSessionLifecycleEvents.UNDO_CANCEL_OPERATION_ID.equals(f.operationId())),
                    java.time.Duration.ofSeconds(3));
        } finally {
            releaseListener.countDown();
            closeOwner(owner);
        }
    }

    @Test
    void attachEventBrokerMigratesOpenSessionUndoCancelListenerToAsyncBroker() throws Exception {
        final Fixture fixture = new Fixture();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, failures::add);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.test");
        owner.activate();

        final java.util.concurrent.CountDownLatch delivered = new java.util.concurrent.CountDownLatch(1);
        final AtomicReference<Thread> callbackThread = new AtomicReference<>();

        try {
            // Open session BEFORE attaching the async broker.
            fixture.manager.open(
                    fixture.host.binding,
                    DOCUMENT,
                    EditSessionOptions.defaults().withUndoCancelListener((cancelled, source) -> {
                        callbackThread.set(Thread.currentThread());
                        delivered.countDown();
                        throw new RuntimeException("migrated listener failure");
                    }),
                    owner.key());

            fixture.manager.attachEventBroker(broker);
            fixture.lock.context.cancelRequest().run();

            assertTrue(
                    delivered.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "migrated undo-cancel listener must be delivered on async broker");
            assertFalse(
                    Thread.currentThread().equals(callbackThread.get()),
                    "migrated undo-cancel listener must execute asynchronously off the host cancel thread");
            dev.turboism.test.concurrent.Await.condition(
                    "migrated listener failure must attribute to exact owner key",
                    () -> failures.stream()
                            .anyMatch(f -> owner.key().equals(f.owner())
                                    && EditSessionLifecycleEvents.UNDO_CANCEL_OPERATION_ID.equals(f.operationId())),
                    java.time.Duration.ofSeconds(3));
        } finally {
            closeOwner(owner);
        }
    }

    @Test
    void retiredOwnerSilencesUndoCancelNotification() throws Exception {
        final Fixture fixture = new Fixture();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.test");
        owner.activate();
        fixture.manager.attachEventBroker(broker);

        final AtomicInteger calls = new AtomicInteger();
        try {
            fixture.manager.open(
                    fixture.host.binding,
                    DOCUMENT,
                    EditSessionOptions.defaults()
                            .withUndoCancelListener((cancelled, source) -> calls.incrementAndGet()),
                    owner.key());

            closeOwner(owner);
            fixture.manager.forceCancelFor("plugin.test", CancelSource.HOST);
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));

            assertEquals(0, calls.get(), "retired owner must not receive undo-cancel notification");
            assertFalse(fixture.editScopeGate.get());
        } finally {
            closeOwner(owner);
        }
    }

    private static void closeOwner(final RuntimeEventBroker.Owner owner) {
        owner.beginClosing();
        owner.awaitQuiescence(java.time.Duration.ofSeconds(2));
        owner.close();
    }

    @Test
    void synchronousFallbackLogsRuntimeExceptionToRuntimeDiagnosticsInsteadOfSwallowing() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final List<String> recordedCategories = new CopyOnWriteArrayList<>();
        final List<Throwable> recordedErrors = new CopyOnWriteArrayList<>();
        RuntimeDiagnostics.clear();
        RuntimeDiagnostics.install((level, component, message, failure) -> {
            if (level == RuntimeDiagnostics.Level.ERROR) {
                recordedCategories.add(component);
                if (failure != null) {
                    recordedErrors.add(failure);
                }
            }
        });
        try {
            final RuntimeException expected = new RuntimeException("sync fallback undo-cancel boom");
            final EditSession session = fixture.manager.open(
                    fixture.host.binding,
                    DOCUMENT,
                    EditSessionOptions.defaults().withUndoCancelListener((cancelled, source) -> {
                        assertFalse(
                                fixture.editScopeGate.get(),
                                "editScopeGate must be released before fallback listener runs");
                        throw expected;
                    }));

            fixture.lock.context.cancelRequest().run();

            assertEquals(EditSessionState.CANCELLED, session.state());
            assertFalse(fixture.editScopeGate.get());
            assertTrue(
                    recordedErrors.contains(expected),
                    "synchronous fallback must log RuntimeException via RuntimeDiagnostics.error");
            assertTrue(recordedCategories.contains("cubism.edit"));
        } finally {
            RuntimeDiagnostics.clear();
        }
    }

    /** Minimal coordinator host so mutual-exclusion tests exercise the real coordinator. */
    private static final class FakeCoordinatorHost implements EditorAuthoringTransactionCoordinator.Host {

        private final EditorAuthoringTransactionCoordinator.Binding binding;
        private final Object edit = new Object();

        FakeCoordinatorHost(final EditorAuthoringTransactionCoordinator.Binding binding) {
            this.binding = binding;
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return binding.documentIdentity().equals(expected.documentIdentity())
                    && binding.documentGeneration() == expected.documentGeneration()
                    && binding.modelIdentity().equals(expected.modelIdentity())
                    && binding.modelGeneration() == expected.modelGeneration();
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding expected, final String label) {
            return edit;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit, final boolean abort) {}

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final java.util.Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement>
                        requirements) {}

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding expected,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.empty();
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code + ":fake";
        }
    }
}
