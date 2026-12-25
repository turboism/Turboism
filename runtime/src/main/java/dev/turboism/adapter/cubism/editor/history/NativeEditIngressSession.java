package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Owns one native edit ingress for the life of one host connection.
 *
 * <p>The host fires undo state-change listeners inline on whichever thread committed the edit, and
 * its listener loop has no exception isolation. The loop therefore only signals this session; the
 * session posts a single drain to the host's own event thread, so every host read and every
 * publication happens after the current host stack, including its undo admission, has unwound.</p>
 *
 * <p>A drain that re-enters an active Turboism operation on the same thread is rejected by
 * {@link dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator#publishObserved},
 * and the ingress counts that as a failure rather than propagating it. Rebinding is keyed on the
 * exact native manager identity, so a document switch or a session replacement always closes the
 * old listener before a new one is registered.</p>
 *
 * <p>The native Editor's app-controller singleton does not exist yet when the host session
 * connects: the runtime admits the host as soon as the project-workspace classes are available,
 * which is before the Editor has built its own controllers, so the very first resolve returns
 * nothing. Host lifecycle callbacks (editor UI readiness, editor startup, and model open/create)
 * invoke {@link #retryBinding()} once the host or document is ready so the ingress attaches
 * without any background polling thread.</p>
 */
public final class NativeEditIngressSession implements AutoCloseable {

    private static final String COMPONENT = "native-edit-ingress";

    /** Observer notified on the host event thread when a standalone {@code CUndoManager} mutates. */
    @FunctionalInterface
    public interface StandaloneManagerObserver {
        /**
         * Records a standalone {@code CUndoManager} observation.
         *
         * @param manager standalone {@code CUndoManager} instance
         * @param resolver active verified {@code editor-model} resolver
         * @param kind lifecycle event kind describing the mutation
         */
        void observe(Object manager, VerifiedMemberResolver resolver, HistoryLifecycleEvent.Kind kind);
    }

    private final NativeEditIngress.Publisher publisher;
    private final NativeEditBeginBridge.BeforeSink beforeSink;
    private final Consumer<Runnable> eventThread;
    private final HistoryLifecycleEvents historyEvents;
    private final Consumer<HistoryEntryDetail> observedDetailConsumer;
    private volatile StandaloneManagerObserver standaloneManagerObserver = (manager, resolver, kind) -> {};
    private final AtomicBoolean drainScheduled = new AtomicBoolean();
    private final AtomicBoolean rebindScheduled = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    private final Object bindLock = new Object();
    private Registration projectFileSubscription;
    private volatile BindingRequest requested;
    private BindingRequest queuedRebind;
    private NativeEditIngress ingress;
    private Object manager;
    private long generation = -1;
    private long bindCount;
    private long attachFailureCount;
    private long drainRequestCount;
    private long drainCount;

    /**
     * Creates a session that never resolves a manager by itself.
     *
     * @param publisher   receives confirmed host-observed operations
     * @param beforeSink  receives native edit starts observed at the hook, off the host stack
     * @param eventThread posts a bounded amount of work onto the host event thread; it must never
     *                    run the work inline, because the caller is the host listener loop
     */
    public NativeEditIngressSession(
            final NativeEditIngress.Publisher publisher,
            final NativeEditBeginBridge.BeforeSink beforeSink,
            final Consumer<Runnable> eventThread) {
        this(publisher, beforeSink, eventThread, new HistoryLifecycleEvents(), detail -> {});
    }

    /**
     * Creates a session with explicit history lifecycle event publication.
     *
     * @param publisher     receives confirmed host-observed operations
     * @param beforeSink    receives native edit starts observed at the hook, off the host stack
     * @param eventThread   posts a bounded amount of work onto the host event thread
     * @param historyEvents publishes history lifecycle events
     */
    public NativeEditIngressSession(
            final NativeEditIngress.Publisher publisher,
            final NativeEditBeginBridge.BeforeSink beforeSink,
            final Consumer<Runnable> eventThread,
            final HistoryLifecycleEvents historyEvents) {
        this(publisher, beforeSink, eventThread, historyEvents, detail -> {});
    }

    /**
     * Creates a session with explicit history lifecycle event publication and post-commit
     * object-state observation.
     *
     * @param publisher              receives confirmed host-observed operations
     * @param beforeSink             receives native edit starts observed at the hook, off the host stack
     * @param eventThread            posts a bounded amount of work onto the host event thread
     * @param historyEvents          publishes history lifecycle events
     * @param observedDetailConsumer receives decoded non-SDK-authored history details after commit
     */
    public NativeEditIngressSession(
            final NativeEditIngress.Publisher publisher,
            final NativeEditBeginBridge.BeforeSink beforeSink,
            final Consumer<Runnable> eventThread,
            final HistoryLifecycleEvents historyEvents,
            final Consumer<HistoryEntryDetail> observedDetailConsumer) {
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.beforeSink = Objects.requireNonNull(beforeSink, "beforeSink");
        this.eventThread = Objects.requireNonNull(eventThread, "eventThread");
        this.historyEvents = Objects.requireNonNull(historyEvents, "historyEvents");
        this.observedDetailConsumer = Objects.requireNonNull(observedDetailConsumer, "observedDetailConsumer");
    }

    /**
     * Attaches to the session event broker so successful model open/create completions trigger
     * coalesced rebinding without imperative fanout from the session composition root.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey owner = broker.pluginOwner("turboism.runtime.native-edit-ingress");
        final Registration previous;
        synchronized (bindLock) {
            if (closed.get()) return;
            previous = projectFileSubscription;
            projectFileSubscription = broker.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
        }
        if (previous != null) {
            previous.close();
        }
    }

    private void onProjectFileAfter(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (result.succeeded()
                && result.request().kind() == ProjectContentKind.MODEL
                && (result.request().operation() == ProjectFileOperationType.OPEN
                        || result.request().operation() == ProjectFileOperationType.CREATE)) {
            retryBinding();
        }
    }

    /**
     * Attaches the observer receiving standalone {@code CUndoManager} mutations (e.g.
     * {@link EditorHistorySnapshotProvider#recordStandaloneNativeObservation}).
     *
     * @param observer callback invoked on the host event thread for standalone managers
     */
    public void setStandaloneManagerObserver(final StandaloneManagerObserver observer) {
        this.standaloneManagerObserver = Objects.requireNonNull(observer, "observer");
    }

    /**
     * Binds the session to the active document's native undo manager.
     *
     * <p>Re-binding to the same manager of the same generation is a no-op. Any other binding closes
     * the previous listener first. A resolver that cannot offer the listener selectors leaves the
     * session inactive instead of throwing, because a host session must still connect.</p>
     *
     * @param generation the editor-UI generation that owns this binding
     * @param resolver   the verified resolver of the active connection
     * @return {@code true} when a listener is attached for this binding
     */
    public boolean bind(final long generation, final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final BindingRequest request;
        synchronized (bindLock) {
            if (closed.get()) return false;
            request = new BindingRequest(generation, resolver);
            requested = request;
            if (ingress != null && this.generation != generation) {
                closeLocked();
            }
            NativeUndoManagerBridge.bind(this::requestDrain);
        }
        return attemptBind(request);
    }

    /**
     * Requests one deferred rebind for the current host/document binding.
     *
     * <p>The request is posted to the same host event thread used for drains and is coalesced while
     * one request is queued. This is the lifecycle-triggered recovery path for a document that was
     * not available when the startup retry budget ended; it performs no work when the session has
     * been deactivated, closed, or superseded by another generation.</p>
     */
    public void retryBinding() {
        final BindingRequest request;
        final boolean schedule;
        synchronized (bindLock) {
            if (closed.get() || requested == null) return;
            request = requested;
            queuedRebind = request;
            schedule = rebindScheduled.compareAndSet(false, true);
        }
        if (!schedule) return;
        postRebind();
    }

    private void postRebind() {
        try {
            eventThread.accept(this::runRebind);
        } catch (Throwable refused) {
            // @containment-exempt: cancels queued rebind before rethrowing fatal
            cancelQueuedRebind();
            FatalErrors.rethrowIfFatal(refused);
        }
    }

    private void runRebind() {
        final BindingRequest request;
        synchronized (bindLock) {
            request = queuedRebind;
            queuedRebind = null;
            if (request == null || closed.get()) {
                rebindScheduled.set(false);
                return;
            }
        }
        if (isCurrent(request)) {
            attemptBind(request);
        }
        final boolean schedule;
        synchronized (bindLock) {
            if (closed.get()) {
                queuedRebind = null;
                rebindScheduled.set(false);
                return;
            }
            schedule = queuedRebind != null;
            if (!schedule) rebindScheduled.set(false);
        }
        if (schedule) postRebind();
    }

    private void cancelQueuedRebind() {
        synchronized (bindLock) {
            queuedRebind = null;
            rebindScheduled.set(false);
        }
    }

    private boolean attemptBind(final BindingRequest request) {
        if (!isCurrent(request)) return false;
        final Object resolved;
        try {
            resolved = EditorHistoryNativeBindings.undoManager(request.resolver());
        } catch (RuntimeException unavailable) {
            // The Editor builds its own controllers later than the host connection is admitted, so
            // the first resolve legitimately finds nothing. Host UI and document lifecycle
            // callbacks invoke retryBinding() when the document becomes ready.
            return false;
        }
        synchronized (bindLock) {
            if (!isCurrentLocked(request)) return false;
            if (ingress != null && this.manager == resolved && this.generation == request.generation()) {
                return true;
            }
            closeLocked();
            final NativeEditIngress candidate = new NativeEditIngress(
                    request.resolver(), resolved, publisher, this::requestDrain, historyEvents, observedDetailConsumer);
            try {
                candidate.attach();
            } catch (RuntimeException refused) {
                attachFailureCount++;
                candidate.close();
                RuntimeDiagnostics.warn(
                        COMPONENT,
                        "Native edit ingress listener was refused on "
                                + resolved.getClass().getName() + ": " + describe(refused));
                return false;
            }
            ingress = candidate;
            // The hook fires from the host's edit entry, which is not the listener's thread
            // contract, so the bridge only queues and asks this session for the same coalesced
            // drain. Binding it here keeps one drain order: observed starts first, then the
            // observation that the commit produced.
            NativeEditBeginBridge.bind(beforeSink, this::requestDrain);
            NativeUndoManagerBridge.bind(this::requestDrain);
            manager = resolved;
            this.generation = request.generation();
            bindCount++;
            RuntimeDiagnostics.info(
                    COMPONENT,
                    "Native edit ingress listening on " + resolved.getClass().getName() + " for editor-UI generation "
                            + request.generation());
        }
        return true;
    }

    /**
     * Detaches the native listener for the current connection but keeps the session reusable.
     *
     * <p>Cleanup runs on every disconnect, including a temporary drop to safe mode that a later
     * connect repairs, so detaching must not be terminal.</p>
     */
    public void deactivate() {
        synchronized (bindLock) {
            clearPendingRebindLocked();
            closeLocked();
        }
    }

    /** Detaches the native listener permanently; later {@link #bind} calls are refused. */
    @Override
    public void close() {
        closed.set(true);
        final Registration subscription;
        synchronized (bindLock) {
            subscription = projectFileSubscription;
            projectFileSubscription = null;
            clearPendingRebindLocked();
            closeLocked();
        }
        if (subscription != null) {
            subscription.close();
        }
    }

    /** {@return whether a native listener is currently attached} */
    public boolean isAttached() {
        synchronized (bindLock) {
            return ingress != null;
        }
    }

    /** {@return the number of successful bindings performed by this session} */
    public long bindCount() {
        synchronized (bindLock) {
            return bindCount;
        }
    }

    /** {@return the number of bindings refused because the listener selectors were unavailable} */
    public long attachFailureCount() {
        synchronized (bindLock) {
            return attachFailureCount;
        }
    }

    /** {@return the number of drains posted onto the host event thread} */
    public long notificationCount() {
        synchronized (bindLock) {
            return ingress == null ? 0 : ingress.notificationCount();
        }
    }

    /** {@return the number of drains posted onto the host event thread} */
    public long drainRequestCount() {
        synchronized (bindLock) {
            return drainRequestCount;
        }
    }

    /** {@return the number of drains actually executed} */
    public long drainCount() {
        synchronized (bindLock) {
            return drainCount;
        }
    }

    /**
     * Classifies and publishes everything observed since the previous drain.
     *
     * <p>Runs on the host event thread and never throws: a publication failure is counted by the
     * ingress. The observer's own sink failure is the only exception this reports, and it is the
     * ingress owner's contract that it does not throw.</p>
     */
    public void drain() {
        drainScheduled.set(false);
        final NativeEditIngress current;
        final BindingRequest activeRequest;
        synchronized (bindLock) {
            current = ingress;
            activeRequest = requested;
        }
        if (current == null && activeRequest == null) return;
        try {
            if (current != null) {
                NativeEditBeginBridge.drain(label -> {
                    historyEvents.before(HistoryLifecycleEvent.Kind.RECORD, Optional.empty());
                    beforeSink.nativeEditStarted(label);
                });
                current.drain();
            }
            final int standaloneEvents = activeRequest == null
                    ? 0
                    : NativeUndoManagerBridge.drain(event -> handleNativeManagerEvent(event, activeRequest));
            if (current != null || standaloneEvents > 0) {
                synchronized (bindLock) {
                    drainCount++;
                }
            }
        } catch (RuntimeException ignored) {
            // A drain failure must not escape onto the host event thread.
        }
    }

    private void handleNativeManagerEvent(
            final NativeUndoManagerBridge.DrainedEvent event, final BindingRequest activeRequest) {
        Object primary;
        synchronized (bindLock) {
            primary = this.manager;
        }
        if (primary == null) {
            try {
                primary = EditorHistoryNativeBindings.undoManager(activeRequest.resolver());
            } catch (RuntimeException unavailable) {
                primary = null;
            }
        }
        // Deduplicate by exact object identity: primary document CUndoManager events already flow
        // through the attached NativeEditIngress listener.
        if (event.manager() == primary) {
            return;
        }
        final HistoryLifecycleEvent.Kind lifecycleKind =
                switch (event.operation()) {
                    case ADD_EDIT -> HistoryLifecycleEvent.Kind.RECORD;
                    case UNDO -> HistoryLifecycleEvent.Kind.UNDO;
                    case REDO -> HistoryLifecycleEvent.Kind.REDO;
                    case CLEAR, REVERT, UNDO_REDO_TO -> HistoryLifecycleEvent.Kind.MOVE_TO;
                };
        try {
            standaloneManagerObserver.observe(event.manager(), activeRequest.resolver(), lifecycleKind);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        final Optional<String> label = resolveStandaloneEditLabel(activeRequest.resolver(), event);
        switch (event.operation()) {
            case ADD_EDIT ->
                publisher.publish(
                        CubismOperation.UPDATE_EDITOR_UI_STATE, CubismOperationOrigin.HOST_UI, Optional.empty(), label);
            case UNDO ->
                publisher.publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            case REDO ->
                publisher.publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
            case CLEAR, REVERT, UNDO_REDO_TO ->
                publisher.publish(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        CubismOperationOrigin.HOST_UI,
                        Optional.empty(),
                        Optional.empty());
        }
    }

    private static Optional<String> resolveStandaloneEditLabel(
            final VerifiedMemberResolver resolver, final NativeUndoManagerBridge.DrainedEvent event) {
        if (event.edit().isEmpty() || !resolver.hasAlias("cubism.editor-history.entry.presentation-name")) {
            return Optional.empty();
        }
        try {
            final Object raw = resolver.invoke(
                    "cubism.editor-history.entry.presentation-name",
                    event.edit().orElseThrow());
            return raw instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /** {@return the number of native edit starts the hook handed to this session} */
    public long observedStartCount() {
        return NativeEditBeginBridge.drainedCount();
    }

    private void requestDrain() {
        if (closed.get()) return;
        if (!drainScheduled.compareAndSet(false, true)) return;
        synchronized (bindLock) {
            drainRequestCount++;
        }
        try {
            eventThread.accept(this::drain);
        } catch (Throwable refused) {
            FatalErrors.rethrowIfFatal(refused);
            // The host listener loop has no exception isolation.
            drainScheduled.set(false);
        }
    }

    private static String describe(final RuntimeException failure) {
        final String message = failure.getMessage();
        final String type = failure.getClass().getName();
        return message == null || message.isBlank() ? type : type + ": " + message;
    }

    private void clearPendingRebindLocked() {
        requested = null;
        queuedRebind = null;
        rebindScheduled.set(false);
    }

    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrent(final BindingRequest request) {
        synchronized (bindLock) {
            return isCurrentLocked(request);
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrentLocked(final BindingRequest request) {
        return !closed.get() && requested == request;
    }

    /** One generation-aware request; identity is the stale-work fence. */
    private record BindingRequest(long generation, VerifiedMemberResolver resolver) {}

    private void closeLocked() {
        NativeEditBeginBridge.unbind();
        NativeUndoManagerBridge.unbind();
        final NativeEditIngress current = ingress;
        ingress = null;
        manager = null;
        generation = -1;
        drainScheduled.set(false);
        if (current != null) current.close();
    }
}
