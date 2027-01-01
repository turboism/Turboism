package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.history.EditorHistoryCallSiteHelper.*;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.AliasLifecycleEvent;
import dev.turboism.sdk.cubism.event.ArtPathLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.GlueLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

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

    private static final List<Class<? extends EventBus.TurboismEvent>> BEFORE_EVENT_TYPES = List.of(
            HistoryLifecycleEvent.Before.class,
            CubismOperationLifecycleEvent.Before.class,
            ModelUpdateEvent.Before.class);

    private static final List<Class<? extends EventBus.TurboismEvent>> OBSERVATION_EVENT_TYPES =
            Stream.<Class<? extends EventBus.TurboismEvent>>concat(
                            BEFORE_EVENT_TYPES.stream(),
                            Stream.of(
                                    HistoryLifecycleEvent.On.class,
                                    HistoryLifecycleEvent.After.class,
                                    CubismOperationLifecycleEvent.On.class,
                                    CubismOperationLifecycleEvent.After.class,
                                    ModelUpdateEvent.On.class,
                                    ModelUpdateEvent.After.class,
                                    DrawableOpacityEvent.On.class,
                                    DrawableOpacityEvent.After.class,
                                    DrawableVisibilityEvent.On.class,
                                    DrawableVisibilityEvent.After.class,
                                    DrawableLockEvent.On.class,
                                    DrawableLockEvent.After.class,
                                    DrawableGeometryEvent.On.class,
                                    DrawableGeometryEvent.After.class,
                                    DeformerOpacityEvent.On.class,
                                    DeformerOpacityEvent.After.class,
                                    DeformerVisibilityEvent.On.class,
                                    DeformerVisibilityEvent.After.class,
                                    DeformerLockEvent.On.class,
                                    DeformerLockEvent.After.class,
                                    RotationDeformerBaseAngleEvent.On.class,
                                    RotationDeformerBaseAngleEvent.After.class,
                                    RotationDeformerFormEvent.On.class,
                                    RotationDeformerFormEvent.After.class,
                                    WarpDeformerGridEvent.On.class,
                                    WarpDeformerGridEvent.After.class,
                                    PartOpacityEvent.On.class,
                                    PartOpacityEvent.After.class,
                                    PartNameEvent.On.class,
                                    PartNameEvent.After.class,
                                    ArtPathLifecycleEvent.On.class,
                                    ArtPathLifecycleEvent.After.class,
                                    AliasLifecycleEvent.On.class,
                                    AliasLifecycleEvent.After.class,
                                    GlueLifecycleEvent.On.class,
                                    GlueLifecycleEvent.After.class))
                    .toList();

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
    private final BooleanSupplier legacyHookDemand;
    private final NativeHistoryDecoderRegistry standaloneDecoders = new NativeHistoryDecoderRegistry();
    private volatile StandaloneManagerObserver standaloneManagerObserver = (manager, resolver, kind) -> {};
    private volatile Runnable primaryHistoryChangeObserver = () -> {};
    private volatile RuntimeEventBroker eventBroker;
    private volatile boolean commitCaptureDemand = true;
    private volatile boolean eventPublicationDemand = true;
    private volatile boolean beforeDemand = true;
    private final AtomicBoolean drainScheduled = new AtomicBoolean();
    private final AtomicBoolean rebindScheduled = new AtomicBoolean();
    private final AtomicBoolean baselineSyncScheduled = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    private final Object bindLock = new Object();
    private Registration projectFileSubscription;
    private Registration projectDocumentSubscription;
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
        this(publisher, beforeSink, eventThread, historyEvents, observedDetailConsumer, () -> false);
    }

    /**
     * Creates a session with explicit history lifecycle event publication, post-commit
     * object-state observation, and a legacy lifecycle hook demand supplier.
     *
     * @param publisher              receives confirmed host-observed operations
     * @param beforeSink             receives native edit starts observed at the hook, off the host stack
     * @param eventThread            posts a bounded amount of work onto the host event thread
     * @param historyEvents          publishes history lifecycle events
     * @param observedDetailConsumer receives decoded non-SDK-authored history details after commit
     * @param legacyHookDemand       returns {@code true} when any legacy lifecycle hook is registered
     */
    public NativeEditIngressSession(
            final NativeEditIngress.Publisher publisher,
            final NativeEditBeginBridge.BeforeSink beforeSink,
            final Consumer<Runnable> eventThread,
            final HistoryLifecycleEvents historyEvents,
            final Consumer<HistoryEntryDetail> observedDetailConsumer,
            final BooleanSupplier legacyHookDemand) {
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.beforeSink = Objects.requireNonNull(beforeSink, "beforeSink");
        this.eventThread = Objects.requireNonNull(eventThread, "eventThread");
        this.historyEvents = Objects.requireNonNull(historyEvents, "historyEvents");
        this.observedDetailConsumer = Objects.requireNonNull(observedDetailConsumer, "observedDetailConsumer");
        this.legacyHookDemand = Objects.requireNonNull(legacyHookDemand, "legacyHookDemand");
    }

    /**
     * Attaches the session event broker so observation and {@code Before} demand are derived
     * event-driven from active plugin subscriptions, and successful document or project-file
     * lifecycle completions (switch, open, create, close) trigger coalesced rebinding without
     * imperative fanout from the session composition root.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey owner = value.pluginOwner("turboism.runtime.native-edit-ingress");
        final Registration previousFileSub;
        final Registration previousDocumentSub;
        synchronized (bindLock) {
            if (closed.get()) {
                return;
            }
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Native edit ingress already belongs to another Runtime event broker.");
            }
            if (eventBroker == value) {
                return;
            }
            eventBroker = value;
            previousFileSub = projectFileSubscription;
            previousDocumentSub = projectDocumentSubscription;
            projectFileSubscription = value.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
            projectDocumentSubscription = value.subscribeInternal(
                    owner,
                    ProjectDocumentLifecycleEvent.After.class,
                    EventPriority.HIGHEST,
                    this::onProjectDocumentAfter);
        }
        if (previousFileSub != null) {
            previousFileSub.close();
        }
        if (previousDocumentSub != null) {
            previousDocumentSub.close();
        }
        value.addSubscriptionDemandListener(this::onSubscriptionDemand);
        refreshDemand();
    }

    /**
     * Re-evaluates commit-capture, event-publication, and {@code Before} demand from the attached
     * event broker and legacy lifecycle hooks, updating the active ingress and bridges without
     * polling.
     */
    public void refreshDemand() {
        final boolean newBefore = computeBeforeDemand();
        final boolean newEventPublication = newBefore || computeObservationDemand();
        final boolean needsDeferredSync;
        synchronized (bindLock) {
            final boolean wasTracking = commitCaptureDemand || eventPublicationDemand;
            eventPublicationDemand = newEventPublication;
            beforeDemand = newBefore;
            final boolean nowTracking = commitCaptureDemand || newEventPublication;
            final NativeEditIngress activeIngress = ingress;
            if (activeIngress != null) {
                activeIngress.setDemand(commitCaptureDemand, newEventPublication);
                NativeEditBeginBridge.setDemandEnabled(newBefore);
            }
            needsDeferredSync = !closed.get()
                    && !wasTracking
                    && nowTracking
                    && activeIngress != null
                    && activeIngress.isBaselineResyncPending();
        }
        if (needsDeferredSync) {
            postBaselineSync();
        }
    }

    /**
     * Enables or disables lightweight commit-time metadata capture when no event subscribers are
     * active. Intended for tests exercising completely dormant-to-active wakeup barriers.
     */
    void setCommitCaptureDemand(final boolean enabled) {
        synchronized (bindLock) {
            commitCaptureDemand = enabled;
        }
        refreshDemand();
    }

    /** {@return whether any observer currently requires semantic or history event publication} */
    public boolean hasObservationDemand() {
        return eventPublicationDemand;
    }

    /** {@return whether any observer currently requires semantic or history event publication} */
    public boolean hasEventPublicationDemand() {
        return eventPublicationDemand;
    }

    /** {@return whether commit-time metadata and gesture capture is enabled for the primary document} */
    public boolean hasCommitCaptureDemand() {
        return commitCaptureDemand;
    }

    /** {@return whether any observer currently requires {@code Before} edit-start observation} */
    public boolean hasBeforeDemand() {
        return beforeDemand;
    }

    boolean isCanvasMoveGestureAttached() {
        synchronized (bindLock) {
            return ingress != null && ingress.isCanvasMoveGestureAttached();
        }
    }

    private void onSubscriptionDemand(final Class<?> ignoredEventType) {
        refreshDemand();
    }

    private boolean computeBeforeDemand() {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null || broker.isSynchronousOnly()) {
            return true;
        }
        for (Class<? extends EventBus.TurboismEvent> type : BEFORE_EVENT_TYPES) {
            if (broker.hasObserversFor(type)) {
                return true;
            }
        }
        return false;
    }

    private boolean computeObservationDemand() {
        if (legacyHookDemand.getAsBoolean()) {
            return true;
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null || broker.isSynchronousOnly()) {
            return true;
        }
        for (Class<? extends EventBus.TurboismEvent> type : OBSERVATION_EVENT_TYPES) {
            if (broker.hasObserversFor(type)) {
                return true;
            }
        }
        return false;
    }

    private void postBaselineSync() {
        if (closed.get()) return;
        if (!baselineSyncScheduled.compareAndSet(false, true)) return;
        try {
            eventThread.accept(this::runBaselineSync);
        } catch (Throwable refused) {
            FatalErrors.rethrowIfFatal(refused);
            baselineSyncScheduled.set(false);
        }
    }

    private void runBaselineSync() {
        baselineSyncScheduled.set(false);
        final NativeEditIngress current;
        synchronized (bindLock) {
            if (closed.get() || !(commitCaptureDemand || eventPublicationDemand)) return;
            current = ingress;
        }
        if (current == null) return;
        try {
            current.syncBaseline();
        } catch (RuntimeException ignored) {
            // A baseline resync failure must not escape onto the host event thread.
        }
    }

    private void onProjectFileAfter(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (result.succeeded()
                && (result.request().operation() == ProjectFileOperationType.OPEN
                        || result.request().operation() == ProjectFileOperationType.CREATE
                        || result.request().operation() == ProjectFileOperationType.CLOSE)) {
            retryBinding();
        }
    }

    private void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        if (!event.succeeded()) {
            return;
        }
        final ProjectDocumentLifecycleEvent.Operation op = event.operation();
        if (op == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE
                || op == ProjectDocumentLifecycleEvent.Operation.OPEN
                || op == ProjectDocumentLifecycleEvent.Operation.CREATE
                || op == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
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
                closePrimaryIngressLocked();
            }
            NativeUndoManagerBridge.bind(this::requestDrain);
            NativeUndoManagerBridge.bindVeto(this::vetoNativeEntry);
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
            NativeEditIngress candidate = null;
            try {
                candidate = new NativeEditIngress(
                        request.resolver(),
                        resolved,
                        publisher,
                        this::requestDrain,
                        historyEvents,
                        observedDetailConsumer);
                candidate.setDemand(commitCaptureDemand, eventPublicationDemand);
                candidate.attach();
            } catch (RuntimeException refused) {
                attachFailureCount++;
                if (candidate != null) {
                    candidate.close();
                }
                closePrimaryIngressLocked();
                NativeUndoManagerBridge.bind(this::requestDrain);
                NativeUndoManagerBridge.bindVeto(this::vetoNativeEntry);
                NativeUndoManagerBridge.clearPrimaryManager();
                RuntimeDiagnostics.warn(
                        COMPONENT,
                        "Native edit ingress listener was refused on "
                                + resolved.getClass().getName() + ": " + describe(refused));
                return false;
            }
            final NativeEditIngress previous = ingress;
            ingress = candidate;
            // The hook fires from the host's edit entry, which is not the listener's thread
            // contract, so the bridge only queues and asks this session for the same coalesced
            // drain. Binding it here keeps one drain order: observed starts first, then the
            // observation that the commit produced.
            NativeEditBeginBridge.bind(beforeSink, this::requestDrain);
            NativeEditBeginBridge.setDemandEnabled(beforeDemand);
            NativeUndoManagerBridge.bind(this::requestDrain);
            NativeUndoManagerBridge.bindVeto(this::vetoNativeEntry);
            NativeUndoManagerBridge.setPrimaryManager(resolved);
            manager = resolved;
            this.generation = request.generation();
            bindCount++;
            if (previous != null) {
                previous.close();
            }
            notifyPrimaryHistoryChanged();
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
        notifyPrimaryHistoryChanged();
    }

    /** Detaches the native listener permanently; later {@link #bind} calls are refused. */
    @Override
    public void close() {
        closed.set(true);
        final Registration fileSubscription;
        final Registration documentSubscription;
        synchronized (bindLock) {
            fileSubscription = projectFileSubscription;
            projectFileSubscription = null;
            documentSubscription = projectDocumentSubscription;
            projectDocumentSubscription = null;
            clearPendingRebindLocked();
            closeLocked();
        }
        notifyPrimaryHistoryChanged();
        if (fileSubscription != null) {
            fileSubscription.close();
        }
        if (documentSubscription != null) {
            documentSubscription.close();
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
        final boolean captureNow;
        final boolean publishNow;
        final boolean beforeNow;
        synchronized (bindLock) {
            current = ingress;
            activeRequest = requested;
            captureNow = commitCaptureDemand;
            publishNow = eventPublicationDemand;
            beforeNow = beforeDemand;
        }
        if (current == null && activeRequest == null) return;
        try {
            boolean ranPrimary = false;
            if (current != null) {
                if (beforeNow || NativeEditBeginBridge.hasPending()) {
                    NativeEditBeginBridge.drain(label -> {
                        historyEvents.before(HistoryLifecycleEvent.Kind.RECORD, Optional.empty());
                        beforeSink.nativeEditStarted(label);
                    });
                    ranPrimary = true;
                }
                if (captureNow || publishNow) {
                    current.drain();
                    ranPrimary = true;
                }
            }
            final int standaloneEvents;
            if (activeRequest == null) {
                standaloneEvents = 0;
            } else {
                final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingStandaloneObservations =
                        new IdentityHashMap<>();
                final List<Object> standaloneObservationOrder = new ArrayList<>();
                final IdentityHashMap<Object, Boolean> reboundManagersThisDrain = new IdentityHashMap<>();
                standaloneEvents = NativeUndoManagerBridge.drain(event -> handleNativeManagerEvent(
                        event,
                        activeRequest,
                        pendingStandaloneObservations,
                        standaloneObservationOrder,
                        reboundManagersThisDrain));
                flushStandaloneObservations(
                        activeRequest.resolver(), pendingStandaloneObservations, standaloneObservationOrder);
            }
            if (ranPrimary || standaloneEvents > 0) {
                synchronized (bindLock) {
                    drainCount++;
                }
            }
        } catch (RuntimeException ignored) {
            // A drain failure must not escape onto the host event thread.
        }
    }

    private void handleNativeManagerEvent(
            final NativeUndoManagerBridge.DrainedEvent event,
            final BindingRequest activeRequest,
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder,
            final IdentityHashMap<Object, Boolean> reboundManagersThisDrain) {
        Object primary;
        synchronized (bindLock) {
            primary = this.manager;
        }
        // Deduplicate by exact object identity: primary document CUndoManager events already flow
        // through the attached NativeEditIngress listener, unless we just rebound to this manager
        // within the same drain batch.
        if (event.manager() == primary && !reboundManagersThisDrain.containsKey(event.manager())) {
            return;
        }
        Object activePrimary;
        try {
            activePrimary = EditorHistoryNativeBindings.undoManager(activeRequest.resolver());
        } catch (RuntimeException unavailable) {
            activePrimary = null;
        }
        if (event.manager() == activePrimary) {
            if (event.manager() != primary) {
                reboundManagersThisDrain.put(event.manager(), Boolean.TRUE);
                attemptBind(activeRequest);
            }
            dispatchReboundPrimaryEvent(activeRequest.resolver(), event);
            return;
        }
        final HistoryLifecycleEvent.Kind lifecycleKind =
                switch (event.operation()) {
                    case ADD_EDIT -> HistoryLifecycleEvent.Kind.RECORD;
                    case UNDO -> HistoryLifecycleEvent.Kind.UNDO;
                    case REDO -> HistoryLifecycleEvent.Kind.REDO;
                    case CLEAR, REVERT, UNDO_REDO_TO, GROUP_CLEAR -> HistoryLifecycleEvent.Kind.MOVE_TO;
                };
        if (pendingObservations.put(event.manager(), lifecycleKind) == null) {
            observationOrder.add(event.manager());
        }
        if (!eventPublicationDemand) {
            return;
        }
        final Optional<String> label = resolveStandaloneEditLabel(activeRequest.resolver(), event);
        switch (event.operation()) {
            case ADD_EDIT -> publishStandaloneAddEdit(activeRequest.resolver(), event, label);
            case UNDO ->
                publisher.publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            case REDO ->
                publisher.publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
            case CLEAR, REVERT, UNDO_REDO_TO, GROUP_CLEAR ->
                publisher.publish(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        CubismOperationOrigin.HOST_UI,
                        Optional.empty(),
                        Optional.empty());
        }
    }

    private void dispatchReboundPrimaryEvent(
            final VerifiedMemberResolver resolver, final NativeUndoManagerBridge.DrainedEvent event) {
        final NativeEditIngress activeIngress;
        synchronized (bindLock) {
            activeIngress = this.manager == event.manager() ? this.ingress : null;
        }
        if (activeIngress == null || !(commitCaptureDemand || eventPublicationDemand)) {
            return;
        }
        switch (event.operation()) {
            case ADD_EDIT -> {
                final Optional<Object> entry =
                        event.edit().isPresent() ? event.edit() : resolveCurrentTipEntry(resolver, event.manager());
                entry.ifPresent(EditorHistoryMetadataRegistry::markNativeIngressObserved);
                final Optional<String> label = entry.isPresent()
                        ? resolveEntryLabel(resolver, entry.orElseThrow())
                        : resolveStandaloneEditLabel(resolver, event);
                activeIngress.accept(
                        new NativeUndoIngressObserver.Event(NativeUndoIngressObserver.Kind.COMMITTED, label, entry));
            }
            case UNDO ->
                activeIngress.accept(new NativeUndoIngressObserver.Event(
                        NativeUndoIngressObserver.Kind.UNDO, Optional.empty(), Optional.empty()));
            case REDO ->
                activeIngress.accept(new NativeUndoIngressObserver.Event(
                        NativeUndoIngressObserver.Kind.REDO, Optional.empty(), Optional.empty()));
            case CLEAR, REVERT, UNDO_REDO_TO, GROUP_CLEAR -> {
                // Rebinding already synchronized the observer baseline to the active manager.
            }
        }
    }

    private static Optional<Object> resolveCurrentTipEntry(
            final VerifiedMemberResolver resolver, final Object undoManager) {
        try {
            if (invokeManagerEntries(resolver, undoManager) instanceof List<?> values
                    && invokeManagerPosition(resolver, undoManager) instanceof Number number) {
                final int index = number.intValue();
                if (index > 0 && index <= values.size()) {
                    return Optional.ofNullable(values.get(index - 1));
                }
            }
        } catch (RuntimeException unavailable) {
            // Fall back to empty entry.
        }
        return Optional.empty();
    }

    private static Optional<String> resolveEntryLabel(final VerifiedMemberResolver resolver, final Object entry) {
        if (!resolver.hasAlias("cubism.editor-history.entry.presentation-name")) {
            return Optional.empty();
        }
        try {
            final Object raw = invokeEntryPresentationName(resolver, entry);
            return raw instanceof String text && !text.isBlank() ? Optional.of(text.strip()) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private void publishStandaloneAddEdit(
            final VerifiedMemberResolver resolver,
            final NativeUndoManagerBridge.DrainedEvent event,
            final Optional<String> label) {
        if (event.edit().isPresent()) {
            final Object edit = event.edit().orElseThrow();
            try {
                final NativeHistoryDecodeResult decoded =
                        standaloneDecoders.decode(resolver, edit, label.orElse("History entry"), true);
                final HistoryEntryDetail detail = decoded.detail().orElse(null);
                if (detail != null) {
                    if (!EditorHistorySnapshotSupport.containsPendingPostState(detail)) {
                        EditorHistoryMetadataRegistry.registerObserved(
                                edit, detail, decoded.observedNativeGroupCount());
                    }
                    final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
                    if (resolution.operation() != CubismOperation.EXECUTE_EDITOR_COMMAND) {
                        publisher.publish(
                                resolution.operation(), CubismOperationOrigin.HOST_UI, resolution.subjectId(), label);
                        return;
                    }
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        publisher.publish(
                CubismOperation.UPDATE_EDITOR_UI_STATE, CubismOperationOrigin.HOST_UI, Optional.empty(), label);
    }

    private void flushStandaloneObservations(
            final VerifiedMemberResolver resolver,
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder) {
        for (final Object standaloneManager : observationOrder) {
            final HistoryLifecycleEvent.Kind kind = pendingObservations.remove(standaloneManager);
            if (kind == null) {
                continue;
            }
            try {
                standaloneManagerObserver.observe(standaloneManager, resolver, kind);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    private static Optional<String> resolveStandaloneEditLabel(
            final VerifiedMemberResolver resolver, final NativeUndoManagerBridge.DrainedEvent event) {
        if (event.edit().isEmpty() || !resolver.hasAlias("cubism.editor-history.entry.presentation-name")) {
            return Optional.empty();
        }
        try {
            final Object raw =
                    invokeEntryPresentationName(resolver, event.edit().orElseThrow());
            return raw instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /** {@return the number of native edit starts the hook handed to this session} */
    public long observedStartCount() {
        return NativeEditBeginBridge.drainedCount();
    }

    /**
     * Registers a lightweight observer invoked whenever the primary native undo manager notifies a
     * change or rebinds, allowing snapshot caches to invalidate without polling.
     *
     * @param observer non-throwing, non-blocking invalidation callback
     */
    public void setPrimaryHistoryChangeObserver(final Runnable observer) {
        this.primaryHistoryChangeObserver = Objects.requireNonNull(observer, "observer");
    }

    private void notifyPrimaryHistoryChanged() {
        try {
            primaryHistoryChangeObserver.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void requestDrain() {
        if (closed.get()) return;
        notifyPrimaryHistoryChanged();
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

    // BindingRequest identity serves as the stale-work fence.
    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrent(final BindingRequest request) {
        synchronized (bindLock) {
            return isCurrentLocked(request);
        }
    }

    // BindingRequest identity serves as the stale-work fence.
    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrentLocked(final BindingRequest request) {
        return !closed.get() && requested == request;
    }

    /** One generation-aware request; identity is the stale-work fence. */
    private record BindingRequest(long generation, VerifiedMemberResolver resolver) {}

    private void closePrimaryIngressLocked() {
        NativeEditBeginBridge.unbind();
        final NativeEditIngress current = ingress;
        ingress = null;
        manager = null;
        generation = -1;
        baselineSyncScheduled.set(false);
        if (current != null) current.close();
    }

    /**
     * Consults one pending native {@code CUndoManager} entry against the session history veto.
     *
     * <p>It runs inline on the host's undo thread, before the entry mutates the host stack, and
     * publishes {@link HistoryLifecycleEvent.BeforeVeto} through the session history publisher. A
     * failure anywhere in the consult allows the host operation.</p>
     *
     * @param kind the operation that is about to run
     * @param targetPosition the requested cursor position, empty when the operation has none
     * @return {@code true} when a subscriber cancelled the entry
     */
    private boolean vetoNativeEntry(
            final HistoryLifecycleEvent.Kind kind, final java.util.Optional<Integer> targetPosition) {
        try {
            return historyEvents.veto(kind, targetPosition).isPresent();
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void closeLocked() {
        NativeEditBeginBridge.unbind();
        NativeUndoManagerBridge.unbind();
        final NativeEditIngress current = ingress;
        ingress = null;
        manager = null;
        generation = -1;
        drainScheduled.set(false);
        baselineSyncScheduled.set(false);
        if (current != null) current.close();
    }
}
