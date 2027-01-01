package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.editor.history.EditorHistoryMetadataRegistry;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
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
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DocumentId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime-owned manager for external-application edit sessions — the port of the
 * official session-manager semantics:
 *
 * <ul>
 *   <li><b>single-session gate:</b> at most one admitted session exists per host; a second
 *   {@link #open} is refused while one is active,</li>
 *   <li><b>mutual exclusion with authoring transactions:</b> a session is refused while the
 *   {@link EditorAuthoringTransactionCoordinator}'s ambient scope is active, and the
 *   coordinator refuses roots while {@link #sessionActive()} holds,</li>
 *   <li><b>host-thread confinement:</b> admission, cancellation, commit, and cleanup all run on
 *   the host UI thread inside {@link EditorEditSessionHost#dispatch} with bounded waiting,</li>
 *   <li><b>UI lock:</b> the official window-disable + invisible modal interceptor + status
 *   dialog mechanism is engaged for the session's duration,</li>
 *   <li><b>cancellation:</b> user, plugin, or host cancellation transitions the session to
 *   {@code CANCELLED}, runs the selected {@link EditSessionRecovery}, disengages the UI lock,
 *   and delivers the {@code NotifyUndoCancel}-equivalent listener event.</li>
 * </ul>
 */
public final class RuntimeEditSessionManager {

    /** Official session label recorded on the native edit token. */
    public static final String SESSION_LABEL = "ExternalAPI.EditBegin";

    private static final String CODE_ADMISSION = "cubism.edit.session-admission";
    private static final String CODE_CONFLICT = "cubism.edit.scope-conflict";
    private static final String CODE_UI_LOCK = "cubism.edit.ui-lock";
    private static final String CODE_CLOSE_FAILED = "cubism.edit.close-failed";
    private static final String CODE_CANCEL_FAILED = "cubism.edit.cancel-failed";

    private static final EditSessionCommitPublisher NOOP_PUBLISHER = (operation, subjectId, label) -> {};

    private final EditorEditSessionHost host;
    private final AtomicBoolean editScopeGate;
    private final EditSessionUiLockFactory uiLockFactory;
    private final EditSessionRecovery.Selector recoverySelector;
    private final Object lock = new Object();
    private final AtomicLong provenanceSequence = new AtomicLong();

    private volatile RuntimeEditSession active;
    private volatile EditSessionCommitPublisher commitPublisher = NOOP_PUBLISHER;
    private volatile EditSessionLifecycleEvents lifecycleEvents = new EditSessionLifecycleEvents();

    /**
     * Creates a manager over one session host sharing the editing-scope gate with the authoring
     * transaction coordinator.
     *
     * @param host native session boundary
     * @param editScopeGate the editing-scope gate shared with {@link
     *     EditorAuthoringTransactionCoordinator}: the manager holds it for a session's whole
     *     lifetime, the coordinator holds it per root transaction, so sessions and transactions
     *     stay mutually exclusive in both directions — and atomically across threads
     * @param uiLockFactory builds the session's UI lock (fake in tests; no real dialogs)
     * @param recoverySelector chooses the cancellation recovery strategy per session
     */
    public RuntimeEditSessionManager(
            final EditorEditSessionHost host,
            final AtomicBoolean editScopeGate,
            final EditSessionUiLockFactory uiLockFactory,
            final EditSessionRecovery.Selector recoverySelector) {
        this.host = Objects.requireNonNull(host, "host");
        this.editScopeGate = Objects.requireNonNull(editScopeGate, "editScopeGate");
        this.uiLockFactory = Objects.requireNonNull(uiLockFactory, "uiLockFactory");
        this.recoverySelector = Objects.requireNonNull(recoverySelector, "recoverySelector");
    }

    /**
     * Creates a production manager over one session host with the Swing UI lock and the
     * capability-driven recovery policy: the official {@code CUndoManager.revert()} path when
     * the capability row binds — as it does on every supported host — compensating recovery
     * otherwise.
     *
     * @param host the host
     * @param editScopeGate the edit scope gate
     */
    public RuntimeEditSessionManager(final EditorEditSessionHost host, final AtomicBoolean editScopeGate) {
        this(
                host,
                editScopeGate,
                new SwingEditSessionUiLockFactory(),
                EditSessionRecoveries.PREFER_REVERT_WHEN_VERIFIED);
    }

    /**
     * The native session boundary the operation families dispatch through:
     * {@link EditorEditSessionHost#dispatch} reaches the host UI thread and {@link
     * EditorEditSessionHost#opsAccess} opens the binding-scoped member surface.
     */
    EditorEditSessionHost host() {
        return host;
    }

    /**
     * Binds the semantic event publisher invoked after a session's native undo group commits.
     *
     * @param publisher callback receiving committed session operations, or {@code null} to reset
     *     to a no-op publisher
     */
    public void bindCommitPublisher(final EditSessionCommitPublisher publisher) {
        this.commitPublisher = publisher == null ? NOOP_PUBLISHER : publisher;
    }

    /**
     * Attaches the session event broker directly to this manager's lifecycle event publisher.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.lifecycleEvents.attachEventBroker(broker);
    }

    /**
     * Binds a session-owned lifecycle event publisher so broker upgrades propagate automatically.
     *
     * @param events the lifecycle publisher, or {@code null} to reset to a detached publisher
     */
    public void bindLifecycleEvents(final EditSessionLifecycleEvents events) {
        this.lifecycleEvents = events == null ? new EditSessionLifecycleEvents() : events;
    }

    /**
     * Reports whether an admitted session is currently open — the signal the authoring
     * coordinator consults to reject new roots. Safe to call from any thread.
     *
     * @return {@code true} if session active succeeds
     */
    public boolean sessionActive() {
        final RuntimeEditSession session = active;
        return session != null && session.isOpen();
    }

    /**
     * Admits a session on the host UI thread.
     *
     * @param binding the binding
     * @param document the document
     * @param options the options
     * @return the open
     * @throws EditUnavailableException when a session is already active, an ambient authoring
     *     transaction is live, the binding is stale or not admitted, or the UI lock cannot engage
     */
    public EditSession open(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final DocumentId document,
            final EditSessionOptions options)
            throws EditSessionException {
        return open(binding, document, options, null);
    }

    /**
     * Admits a session on the host UI thread with explicit plugin-generation ownership for
     * undo-cancel event attribution.
     *
     * @param binding the binding
     * @param document the document
     * @param options the options
     * @param owner owning plugin event generation key, or {@code null} to resolve by
     *     {@code binding.pluginId()}
     * @return the open session
     * @throws EditUnavailableException when a session is already active, an ambient authoring
     *     transaction is live, the binding is stale or not admitted, or the UI lock cannot engage
     */
    public EditSession open(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final DocumentId document,
            final EditSessionOptions options,
            final PluginEventOwnerKey owner)
            throws EditSessionException {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(options, "options");
        return host.dispatch("edit-session.open", () -> openOnHostThread(binding, document, options, owner));
    }

    /**
     * Cancels one admitted session: transitions it to {@code CANCELLED} before recovery so in
     * parallel operations already fail as cancelled, runs the selected recovery, disengages the
     * UI lock, and delivers the undo-cancel listener event for non-plugin sources.
     */
    EditSessionCloseResult cancel(final RuntimeEditSession session, final CancelSource source)
            throws EditSessionException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(source, "source");
        return host.dispatch(
                "edit-session.cancel",
                () -> cancelOnHostThread(
                        session, source, EditSessionLifecycleEvent.Kind.CANCEL, source == CancelSource.PLUGIN, true));
    }

    private EditSessionCloseResult cancelOnHostThread(
            final RuntimeEditSession session,
            final CancelSource source,
            final EditSessionLifecycleEvent.Kind kind,
            final boolean consultVeto,
            final boolean throwIfInactive)
            throws EditSessionException {
        synchronized (lock) {
            if (session.state() != EditSessionState.OPEN || active != session) {
                if (throwIfInactive) {
                    throw sessionUnavailable(session);
                }
                return null;
            }
        }
        final DocumentId document = session.document();
        final String pluginId = session.binding().pluginId();
        final Optional<CancelSource> cancelSource = Optional.of(source);
        final EditSessionLifecycleEvents events = this.lifecycleEvents;
        if (consultVeto) {
            final Optional<String> vetoReason = events.veto(kind, document, pluginId, cancelSource);
            if (vetoReason.isPresent()) {
                throw new EditUnavailableException(
                        CODE_CANCEL_FAILED, "Edit session cancel was vetoed: " + vetoReason.orElseThrow());
            }
        }
        events.before(kind, document, pluginId, cancelSource);
        boolean inactive = false;
        synchronized (lock) {
            final RuntimeEditSession current = active;
            if (session.state() != EditSessionState.OPEN || current != session) {
                inactive = true;
            } else {
                session.markCancelled(source);
                session.clearRecordedOperations();
                active = null;
            }
        }
        if (inactive) {
            events.after(kind, document, pluginId, false, cancelSource);
            if (throwIfInactive) {
                throw sessionUnavailable(session);
            }
            return null;
        }
        EditSessionCloseResult result;
        try {
            final EditSessionRecovery recovery = Objects.requireNonNull(
                    recoverySelector.select(host, session.binding()), "recovery selector result");
            recovery.recover(
                    host,
                    new EditSessionRecoveryRequest(
                            session.binding(), session.editToken(), session.historyBefore(), message -> {
                                try {
                                    session.uiLock().log(message);
                                } catch (RuntimeException ignored) {
                                    // diagnostics must never mask the recovery outcome
                                }
                            }));
            result = EditSessionCloseResult.cancelled(source);
        } catch (EditSessionException | RuntimeException failure) {
            result = EditSessionCloseResult.failed(host.diagnosticId(CODE_CANCEL_FAILED, failure));
        }
        disengage(session);
        editScopeGate.set(false);
        notifyUndoCancelled(session, source, events);
        final boolean succeeded = result.outcome() == EditSessionCloseOutcome.CANCELLED;
        if (succeeded) {
            events.on(kind, document, pluginId, cancelSource);
        }
        events.after(kind, document, pluginId, succeeded, cancelSource);
        return result;
    }

    /**
     * Commits one admitted session: the native edit is ended for commit and the post-session
     * refresh runs before the UI lock releases.
     */
    EditSessionCloseResult close(final RuntimeEditSession session) throws EditSessionException {
        Objects.requireNonNull(session, "session");
        return host.dispatch("edit-session.close", () -> {
            synchronized (lock) {
                if (session.state() != EditSessionState.OPEN || active != session) {
                    throw sessionUnavailable(session);
                }
            }
            final DocumentId document = session.document();
            final String pluginId = session.binding().pluginId();
            final EditSessionLifecycleEvents events = this.lifecycleEvents;
            final Optional<String> vetoReason =
                    events.veto(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, Optional.empty());
            if (vetoReason.isPresent()) {
                throw new EditUnavailableException(
                        CODE_CLOSE_FAILED, "Edit session commit was vetoed: " + vetoReason.orElseThrow());
            }
            events.before(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, Optional.empty());
            boolean inactive = false;
            synchronized (lock) {
                final RuntimeEditSession current = active;
                if (session.state() != EditSessionState.OPEN || current != session) {
                    inactive = true;
                } else {
                    session.markClosed();
                    active = null;
                }
            }
            if (inactive) {
                events.after(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, false, Optional.empty());
                throw sessionUnavailable(session);
            }
            try {
                // A host-side beginEdit during the session (deferred palette/selection
                // callbacks included) replaces currentUndo without closing the session's
                // group — committing now would push the foreign group and orphan the
                // session's undoables. Restore the pre-session state and report failure.
                final Object currentGroup = host.currentEditGroup(session.binding());
                if (currentGroup != session.editToken()) {
                    try {
                        session.uiLock()
                                .log("edit-session close: the session undo group was displaced by a "
                                        + "host-side edit; reconciling to the pre-session state");
                    } catch (RuntimeException ignored) {
                        // diagnostics must never mask the close outcome
                    }
                    try {
                        EditSessionRecoveries.reconcileToStart(
                                host,
                                new EditSessionRecoveryRequest(
                                        session.binding(), session.editToken(), session.historyBefore(), message -> {
                                            try {
                                                session.uiLock().log(message);
                                            } catch (RuntimeException ignored) {
                                                // diagnostics are advisory
                                            }
                                        }));
                    } catch (EditSessionException | RuntimeException reconcileFailure) {
                        session.clearRecordedOperations();
                        disengage(session);
                        session.closeUndoCancelSubscription();
                        editScopeGate.set(false);
                        events.after(
                                EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, false, Optional.empty());
                        return EditSessionCloseResult.failed(host.diagnosticId(CODE_CLOSE_FAILED, reconcileFailure));
                    }
                    session.clearRecordedOperations();
                    disengage(session);
                    session.closeUndoCancelSubscription();
                    editScopeGate.set(false);
                    events.after(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, false, Optional.empty());
                    return EditSessionCloseResult.failed(host.diagnosticId(
                            CODE_CLOSE_FAILED,
                            new IllegalStateException("Editor edit session group was displaced by a host-side edit")));
                }
                // Claim provenance on the native edit token BEFORE host.endEdit exposes the
                // entry to NativeEditIngress so duplicate HOST_UI events are suppressed.
                EditorHistoryMetadataRegistry.registerTransaction(
                        session.editToken(), "edit-session-" + provenanceSequence.incrementAndGet());
                host.endEdit(session.binding(), session.editToken(), false);
            } catch (RuntimeException failure) {
                session.clearRecordedOperations();
                try {
                    host.endEdit(session.binding(), session.editToken(), true);
                } catch (RuntimeException abortFailure) {
                    failure.addSuppressed(abortFailure);
                }
                disengage(session);
                session.closeUndoCancelSubscription();
                editScopeGate.set(false);
                events.after(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, false, Optional.empty());
                return EditSessionCloseResult.failed(host.diagnosticId(CODE_CLOSE_FAILED, failure));
            }
            try {
                host.refreshAfterSession(session.binding());
            } catch (RuntimeException ignored) {
                // post-session refresh is best-effort; the commit already landed
            }
            disengage(session);
            session.closeUndoCancelSubscription();
            editScopeGate.set(false);
            flushCommittedOperations(session);
            events.on(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, Optional.empty());
            events.after(EditSessionLifecycleEvent.Kind.COMMIT, document, pluginId, true, Optional.empty());
            return EditSessionCloseResult.committed();
        });
    }

    /**
     * Forcibly cancels the active session when it belongs to {@code pluginId} — the plugin
     * disable / project close cleanup path. No-op when no session is active or the active
     * session is owned by another plugin.
     *
     * @param pluginId the plugin id
     * @param source the source
     * @throws dev.turboism.sdk.cubism.edit.EditSessionException if an error occurs
     */
    public void forceCancelFor(final String pluginId, final CancelSource source) throws EditSessionException {
        final String owner = Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(source, "source");
        host.dispatch("edit-session.force-cancel", () -> {
            final RuntimeEditSession session = active;
            if (session == null || !session.binding().pluginId().equals(owner)) {
                return null;
            }
            return cancelOnHostThread(session, source, EditSessionLifecycleEvent.Kind.FORCE_CANCEL, false, false);
        });
    }

    /**
     * Forcibly cancels one specific session — used by staleness detection inside the operation
     * gate so a switched/closed document tears the session down instead of admitting work.
     */
    void forceCancel(final RuntimeEditSession session, final CancelSource source) throws EditSessionException {
        host.dispatch(
                "edit-session.force-cancel",
                () -> cancelOnHostThread(session, source, EditSessionLifecycleEvent.Kind.FORCE_CANCEL, false, false));
    }

    /** Reports whether the session's binding went stale (document/model switched or closed). */
    boolean isStale(final RuntimeEditSession session) {
        try {
            return !host.isCurrent(session.binding());
        } catch (RuntimeException failure) {
            return true;
        }
    }

    void log(final RuntimeEditSession session, final String message) throws EditSessionException {
        host.dispatch("edit-session.log", () -> {
            requireActive(session);
            session.uiLock().log(message);
            return null;
        });
    }

    void progress(final RuntimeEditSession session, final double value) throws EditSessionException {
        host.dispatch("edit-session.progress", () -> {
            requireActive(session);
            session.uiLock().progress(value);
            return null;
        });
    }

    private RuntimeEditSession openOnHostThread(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final DocumentId document,
            final EditSessionOptions options,
            final PluginEventOwnerKey owner)
            throws EditSessionException {
        final String pluginId = binding.pluginId();
        final EditSessionLifecycleEvents events = this.lifecycleEvents;
        final Optional<String> vetoReason =
                events.veto(EditSessionLifecycleEvent.Kind.OPEN, document, pluginId, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new EditUnavailableException(
                    CODE_ADMISSION, "Edit session open was vetoed: " + vetoReason.orElseThrow());
        }
        events.before(EditSessionLifecycleEvent.Kind.OPEN, document, pluginId, Optional.empty());
        final EditSessionLifecycleEvents.UndoCancelSubscription undoCancelSubscription = options.undoCancelListener()
                .map(listener -> events.registerUndoCancelListener(owner, pluginId, listener))
                .orElse(null);
        final AtomicReference<RuntimeEditSession> pending = new AtomicReference<>();
        final RuntimeEditSession admitted;
        try {
            synchronized (lock) {
                // One atomic admission covers both exclusion directions: a held gate means either an
                // active session or a live authoring transaction root.
                if (!editScopeGate.compareAndSet(false, true)) {
                    throw new EditUnavailableException(
                            CODE_CONFLICT, "Another editing scope (edit session or authoring transaction) is active");
                }
                try {
                    if (!host.isCurrent(binding)) {
                        throw new EditUnavailableException(
                                CODE_ADMISSION, "The requested document is not the active modeling document");
                    }
                    if (!host.admits(binding)) {
                        throw new EditUnavailableException(
                                CODE_ADMISSION, "The connected Cubism editor does not admit external edit sessions");
                    }
                    final HistorySnapshot before = host.history(binding);
                    if (before.availability() != HistorySnapshot.Availability.AVAILABLE) {
                        throw new EditUnavailableException(
                                CODE_ADMISSION,
                                "The native Undo history is unavailable; the session cannot be admitted");
                    }
                    final Object editToken = host.beginEdit(binding, SESSION_LABEL);
                    final EditSessionUiLock uiLock;
                    try {
                        uiLock = Objects.requireNonNull(
                                uiLockFactory.create(new EditSessionUiLockContext(host.mainWindow(binding), () -> {
                                    final RuntimeEditSession session = pending.get();
                                    if (session != null) {
                                        try {
                                            cancel(session, CancelSource.USER);
                                        } catch (EditSessionException ignored) {
                                            // the session is already in a terminal state
                                        }
                                    }
                                })),
                                "ui lock");
                        try {
                            uiLock.engage(options.silent());
                        } catch (RuntimeException engageFailure) {
                            // A partially engaged lock still owns the main-window disable and
                            // any dialog or pulse timer it already created — release it before
                            // aborting the native edit.
                            try {
                                uiLock.disengage();
                            } catch (RuntimeException disengageFailure) {
                                engageFailure.addSuppressed(disengageFailure);
                            }
                            throw engageFailure;
                        }
                    } catch (RuntimeException failure) {
                        try {
                            host.endEdit(binding, editToken, true);
                        } catch (RuntimeException abortFailure) {
                            failure.addSuppressed(abortFailure);
                        }
                        throw new EditUnavailableException(
                                CODE_UI_LOCK, "The edit session UI lock could not engage: " + failure.getMessage());
                    }
                    final RuntimeEditSession session;
                    try {
                        session = new RuntimeEditSession(
                                this,
                                binding,
                                editToken,
                                document,
                                options,
                                uiLock,
                                before,
                                owner,
                                undoCancelSubscription);
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: cleans up uiLock and aborts native edit before rethrowing with fatal
                        // prioritized
                        Throwable toThrow = failure;
                        // The session never reaches `active`, so no close path will ever
                        // disengage the engaged lock — release it and abort the native edit
                        // bracket before reporting the admission failure.
                        try {
                            uiLock.disengage();
                        } catch (RuntimeException | Error disengageFailure) {
                            // @containment-exempt: disengage cleanup merged, prioritizing fatal error
                            toThrow = FatalErrors.mergeForCleanup(toThrow, disengageFailure);
                        }
                        try {
                            host.endEdit(binding, editToken, true);
                        } catch (RuntimeException | Error abortFailure) {
                            // @containment-exempt: abort cleanup merged, prioritizing fatal error
                            toThrow = FatalErrors.mergeForCleanup(toThrow, abortFailure);
                        }
                        throw FatalErrors.propagate(toThrow);
                    }
                    pending.set(session);
                    active = session;
                    admitted = session;
                } catch (EditSessionException | RuntimeException | Error failure) {
                    // @containment-exempt: releases editScopeGate before rethrowing
                    editScopeGate.set(false);
                    throw failure;
                }
            }
        } catch (EditSessionException | RuntimeException | Error failure) {
            // @containment-exempt: releases undoCancelSubscription and publishes paired After(false) outside lock
            if (undoCancelSubscription != null) {
                undoCancelSubscription.close();
            }
            FatalErrors.rethrowIfFatal(failure);
            events.after(EditSessionLifecycleEvent.Kind.OPEN, document, pluginId, false, Optional.empty());
            throw failure;
        }
        events.on(EditSessionLifecycleEvent.Kind.OPEN, document, pluginId, Optional.empty());
        events.after(EditSessionLifecycleEvent.Kind.OPEN, document, pluginId, true, Optional.empty());
        return admitted;
    }

    private void requireActive(final RuntimeEditSession session) throws EditSessionException {
        synchronized (lock) {
            if (session.state() == EditSessionState.CANCELLED) {
                throw new EditCancelledException(
                        Objects.requireNonNullElse(session.cancelledBy().orElse(null), CancelSource.HOST));
            }
            if (session.state() != EditSessionState.OPEN || active != session) {
                throw new EditUnavailableException("EditSession operation");
            }
        }
    }

    private EditSessionException sessionUnavailable(final RuntimeEditSession session) {
        if (session.state() == EditSessionState.CANCELLED) {
            return new EditCancelledException(session.cancelledBy().orElse(CancelSource.HOST));
        }
        return new EditUnavailableException("EditSession operation");
    }

    private void disengage(final RuntimeEditSession session) {
        try {
            session.uiLock().disengage();
        } catch (RuntimeException failure) {
            try {
                host.diagnosticId(CODE_UI_LOCK, failure);
            } catch (RuntimeException ignored) {
                // A non-fatal diagnostic failure must never mask the close outcome.
            }
        }
    }

    private void notifyUndoCancelled(
            final RuntimeEditSession session, final CancelSource source, final EditSessionLifecycleEvents events) {
        if (source == CancelSource.PLUGIN) {
            session.closeUndoCancelSubscription();
            return;
        }
        final Optional<EditSessionListener> listener = session.options().undoCancelListener();
        if (listener.isEmpty()) {
            session.closeUndoCancelSubscription();
            return;
        }
        events.notifyUndoCancelled(session.undoCancelSubscription(), session, source, listener.orElseThrow());
    }

    private void flushCommittedOperations(final RuntimeEditSession session) {
        final List<RecordedEditOperation> committed = session.drainRecordedOperations();
        if (committed.isEmpty()) {
            return;
        }
        final EditSessionCommitPublisher publisher = commitPublisher;
        for (final RecordedEditOperation recorded : committed) {
            try {
                publisher.publish(recorded.operation(), recorded.subjectId(), recorded.label());
            } catch (RuntimeException ignored) {
                // a listener/publisher failure must never mask a committed session close
            }
        }
    }
}
