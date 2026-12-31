package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.ImmutableSnapshotFactory;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowSelectionSignals;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Session-owned, query-independent publisher of {@link SelectionChangedEvent}.
 *
 * <p>Observation is demand-driven: a host selection change reported by the woven parameter-row
 * gate ({@link ParameterRowSelectionSignals}), a relevant plugin subscription, or an explicit
 * request each queue exactly one observation, and a demand that arrives while a read is in flight
 * is satisfied by one further read after it completes. Nothing ticks by itself, so an idle session
 * never touches the host. A read never touches the host on the caller's thread: it is dispatched
 * onto the bounded serialized
 * {@link SharedAsyncHostReadLane} every plugin-scoped host read already uses, so a slow or
 * unresponsive host read cannot stall unrelated runtime timers or session close. At most one
 * physical observation runs at a time. A saturated lane delays the request until a retry.</p>
 *
 * <p>Each completed observation commits through the runtime-owned baseline
 * ({@link RuntimeEventBroker#observationBaseline}) shared with the query path, via
 * {@link SelectionObservation#commit}: identical state observed through either path never
 * produces duplicate events, the first observation only establishes the baseline, and a
 * strictly older same-source revision cannot regress a newer committed baseline. The observed
 * identity excludes {@code activeProjectId} — see {@link SelectionSummaries#observedIdentity}.</p>
 *
 * <p>Demand gating: an observation runs only while the broker reports at least one active
 * subscription capable of receiving {@link SelectionChangedEvent}. When the last subscription
 * closes, further demands are ignored; a later subscription re-activates observation through
 * {@link #signalDemand()}, which the broker invokes from its subscription-demand hook.
 * {@link #close()} stops observation for session teardown and fences any in-flight read from
 * committing or publishing afterwards.</p>
 *
 * <p>Degradation handling: the host gate exists on every reviewed Cubism Editor host whose
 * parameter-palette bytecode was admitted and rewoven ({@code parameter-row-repaint.json}). If the
 * gate is absent ({@link ParameterRowRepaintBridge#SELECTION_UPDATE_PROPERTY} unset) or a single
 * observation fails, the publisher logs a structured degradation diagnostic and relies on
 * on-demand re-triggering from host/window/user-interaction AWT events and subscription demand —
 * never a periodic or self-rescheduling timer.</p>
 */
public final class SelectionObservationPublisher implements AutoCloseable {

    private static final String DIAGNOSTIC_COMPONENT = "selection-observation";
    private static final String FRAME_TITLE = "title";

    private static final SelectionSnapshot EMPTY_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final HostSnapshotSource source;
    private final SharedAsyncHostReadLane hostReads;
    private final RuntimeEventBroker eventBroker;
    private final AtomicReference<SelectionObservation> observedSelection;
    private final AutoCloseable hostSelectionSignals;
    private final AtomicBoolean hostUpdateQueued = new AtomicBoolean();
    private final PropertyChangeListener titleChange = event -> {
        if (this.windowListening) {
            afterHostUpdate();
        }
    };
    private final AWTEventListener windowEvents = this::onWindowEvent;
    private final AWTEventListener degradedInputEvents = this::onDegradedInputEvent;
    private final Object lifecycle = new Object();
    private final ImmutableSnapshotFactory snapshots = new ImmutableSnapshotFactory();
    private boolean readInFlight;
    private boolean awtReconciling;
    private boolean windowListenerInstalled;
    private boolean degradedInputListenerInstalled;
    private volatile boolean windowListening;
    private volatile boolean degradedInputListening;
    private final dev.turboism.adapter.cubism.lifecycle.ProjectDocumentLifecycleEvents documentEvents =
            new dev.turboism.adapter.cubism.lifecycle.ProjectDocumentLifecycleEvents();
    private final AtomicLong operationSequence = new AtomicLong();
    private String observedDocumentId;
    private String observedContentId;
    private String observedModelId;
    private String lastNonNullDocumentId;
    private String lastNonNullModelId;
    private boolean documentBaselineEstablished;

    private SelectionProbe lastProbe;
    private long lastProbeVersion = -1L;
    /** Demand remembered while a read is in flight; consumed by exactly one further read. */
    private boolean pendingObservation;

    private boolean lastObservationFailed;
    private boolean missingGateDiagnosticLogged;
    private boolean failureDiagnosticLogged;

    private boolean closed;

    /**
     * Creates a new {@code SelectionObservationPublisher} instance.
     *
     * @param source the source
     * @param hostReads the host reads
     * @param scheduler the scheduler
     * @param eventBroker the event broker
     * @param observedSelection the observed selection
     */
    public SelectionObservationPublisher(
            final HostSnapshotSource source,
            final SharedAsyncHostReadLane hostReads,
            final RuntimeScheduler scheduler,
            final RuntimeEventBroker eventBroker,
            final AtomicReference<SelectionObservation> observedSelection) {
        this.source = Objects.requireNonNull(source, "source");
        this.hostReads = Objects.requireNonNull(hostReads, "hostReads");
        Objects.requireNonNull(scheduler, "scheduler");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.observedSelection = Objects.requireNonNull(observedSelection, "observedSelection");
        this.eventBroker.addSubscriptionDemandListener(this::onSubscriptionDemand);
        this.documentEvents.attachEventBroker(this.eventBroker);
        this.hostSelectionSignals = ParameterRowSelectionSignals.subscribe(this.eventBroker, this::afterHostUpdate);
        reconcileAwtListeners();
    }

    /** Cubism completes the selection or document mutation after its synchronous callbacks return. */
    private void afterHostUpdate() {
        if (hostUpdateQueued.compareAndSet(false, true)) {
            EdtDispatch.postDeferred("selection-observation-publisher", () -> {
                hostUpdateQueued.set(false);
                requestObservation();
            });
        }
    }

    /** Handles window lifecycle events for document switches while observation demand is active. */
    private void onWindowEvent(final AWTEvent event) {
        if (!windowListening) {
            return;
        }
        if (event instanceof WindowEvent window && window.getWindow() instanceof Frame frame) {
            if (event.getID() == WindowEvent.WINDOW_OPENED) {
                watchFrame(frame);
                afterHostUpdate();
            } else if (event.getID() == WindowEvent.WINDOW_CLOSED) {
                frame.removePropertyChangeListener(FRAME_TITLE, titleChange);
            }
        }
    }

    /**
     * Handles user-interaction events only when degraded (missing host gate or prior observation
     * failure) so recovery stays purely event-driven without any periodic timer or EDT lock
     * contention.
     */
    void onDegradedInputEvent(final AWTEvent event) {
        if (!degradedInputListening) {
            return;
        }
        final int id = event.getID();
        if (id == MouseEvent.MOUSE_RELEASED || id == KeyEvent.KEY_RELEASED) {
            afterHostUpdate();
        }
    }

    private void watchFrame(final Frame frame) {
        if (!windowListening) {
            return;
        }
        frame.removePropertyChangeListener(FRAME_TITLE, titleChange);
        frame.addPropertyChangeListener(FRAME_TITLE, titleChange);
        if (!windowListening) {
            frame.removePropertyChangeListener(FRAME_TITLE, titleChange);
        }
    }

    private void reconcileAwtListeners() {
        if (GraphicsEnvironment.isHeadless()) {
            synchronized (lifecycle) {
                final boolean activeDemand = !closed && hasDemand();
                windowListening = activeDemand;
                degradedInputListening = activeDemand && (lastObservationFailed || !hostSelectionGateInstalled());
            }
            return;
        }
        synchronized (lifecycle) {
            if (awtReconciling) {
                return;
            }
            awtReconciling = true;
        }
        try {
            while (true) {
                final boolean attachWindow;
                final boolean detachWindow;
                final boolean attachDegradedInput;
                final boolean detachDegradedInput;
                synchronized (lifecycle) {
                    final boolean activeDemand = !closed && hasDemand();
                    final boolean desiredWindow = activeDemand;
                    final boolean desiredDegradedInput =
                            activeDemand && (lastObservationFailed || !hostSelectionGateInstalled());
                    windowListening = desiredWindow;
                    degradedInputListening = desiredDegradedInput;
                    attachWindow = desiredWindow && !windowListenerInstalled;
                    detachWindow = !desiredWindow && windowListenerInstalled;
                    attachDegradedInput = desiredDegradedInput && !degradedInputListenerInstalled;
                    detachDegradedInput = !desiredDegradedInput && degradedInputListenerInstalled;
                    if (!attachWindow && !detachWindow && !attachDegradedInput && !detachDegradedInput) {
                        awtReconciling = false;
                        return;
                    }
                }
                final Toolkit toolkit = Toolkit.getDefaultToolkit();
                boolean windowNowInstalled = windowListenerInstalled;
                boolean degradedNowInstalled = degradedInputListenerInstalled;
                if (attachWindow) {
                    toolkit.addAWTEventListener(windowEvents, AWTEvent.WINDOW_EVENT_MASK);
                    windowNowInstalled = true;
                    for (final Frame frame : Frame.getFrames()) {
                        watchFrame(frame);
                    }
                } else if (detachWindow) {
                    toolkit.removeAWTEventListener(windowEvents);
                    windowNowInstalled = false;
                    for (final Frame frame : Frame.getFrames()) {
                        frame.removePropertyChangeListener(FRAME_TITLE, titleChange);
                    }
                }
                if (attachDegradedInput) {
                    toolkit.addAWTEventListener(
                            degradedInputEvents, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
                    degradedNowInstalled = true;
                } else if (detachDegradedInput) {
                    toolkit.removeAWTEventListener(degradedInputEvents);
                    degradedNowInstalled = false;
                }
                synchronized (lifecycle) {
                    windowListenerInstalled = windowNowInstalled;
                    degradedInputListenerInstalled = degradedNowInstalled;
                }
            }
        } catch (RuntimeException | Error failure) {
            synchronized (lifecycle) {
                awtReconciling = false;
            }
            throw failure;
        }
    }

    boolean isWindowListenerInstalled() {
        synchronized (lifecycle) {
            return windowListenerInstalled;
        }
    }

    boolean isDegradedInputListenerInstalled() {
        synchronized (lifecycle) {
            return degradedInputListenerInstalled;
        }
    }

    /**
     * Re-evaluates demand and requests one observation. Idempotent; invoked when a relevant
     * subscription is added and once at session wiring time.
     */
    public void signalDemand() {
        requestObservation();
    }

    private void onSubscriptionDemand(final Class<?> subscribedType) {
        if (subscribedType.isAssignableFrom(SelectionChangedEvent.class)
                || subscribedType.isAssignableFrom(ProjectDocumentLifecycleEvent.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.Before.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.On.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.After.class)) {
            signalDemand();
        }
    }

    /** Activates observation when any plugin subscribes to selection, document-switch, or operation events. */
    private boolean hasDemand() {
        return eventBroker.hasObserversFor(SelectionChangedEvent.class)
                || eventBroker.hasObserversFor(ProjectDocumentLifecycleEvent.class)
                || eventBroker.hasObserversFor(CubismOperationLifecycleEvent.Before.class)
                || eventBroker.hasObserversFor(CubismOperationLifecycleEvent.On.class)
                || eventBroker.hasObserversFor(CubismOperationLifecycleEvent.After.class);
    }

    /**
     * Queues one observation.
     *
     * <p>Coalesced: a request that arrives while a read is in flight is remembered and satisfied by
     * exactly one further read, so a burst of host signals costs one extra host read instead of one
     * read per signal.</p>
     */
    public void requestObservation() {
        final boolean shouldReturn;
        final boolean logMissingGate;
        final boolean logSaturated;
        synchronized (lifecycle) {
            if (closed || !hasDemand()) {
                shouldReturn = true;
                logMissingGate = false;
                logSaturated = false;
            } else {
                shouldReturn = false;
                if (!hostSelectionGateInstalled() && !missingGateDiagnosticLogged) {
                    missingGateDiagnosticLogged = true;
                    logMissingGate = true;
                } else {
                    logMissingGate = false;
                }
                if (readInFlight) {
                    pendingObservation = true;
                    logSaturated = false;
                } else {
                    readInFlight = hostReads.offerSessionObservation(this::observeSafely);
                    if (!readInFlight) {
                        lastObservationFailed = true;
                        logSaturated = !failureDiagnosticLogged;
                        failureDiagnosticLogged = true;
                    } else {
                        logSaturated = false;
                    }
                }
            }
        }
        reconcileAwtListeners();
        if (shouldReturn) {
            return;
        }
        if (logMissingGate) {
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_COMPONENT,
                    "SELECTION_OBSERVATION_DEGRADED: woven host selection gate is absent; "
                            + "periodic polling is disabled and observation will trigger on demand from "
                            + "host/window/user-interaction events.");
        }
        if (logSaturated) {
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_COMPONENT,
                    "SELECTION_OBSERVATION_DEGRADED: shared async host-read lane rejected observation; "
                            + "awaiting next event-driven trigger.");
        }
    }

    private void observeSafely() {
        Throwable observationFailure = null;
        try {
            observeOnce();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observationFailure = failure;
        } finally {
            final boolean logFailure;
            final boolean runPending;
            synchronized (lifecycle) {
                readInFlight = false;
                if (observationFailure != null) {
                    lastObservationFailed = true;
                    logFailure = !failureDiagnosticLogged;
                    failureDiagnosticLogged = true;
                } else {
                    lastObservationFailed = false;
                    failureDiagnosticLogged = false;
                    logFailure = false;
                }
                runPending = pendingObservation;
                pendingObservation = false;
            }
            if (runPending) {
                requestObservation();
            } else {
                reconcileAwtListeners();
            }
            if (logFailure) {
                RuntimeDiagnostics.warn(
                        DIAGNOSTIC_COMPONENT,
                        "SELECTION_OBSERVATION_DEGRADED: selection observation failed ("
                                + observationFailure.getClass().getSimpleName()
                                + "); awaiting next event-driven trigger.");
            }
        }
    }

    /** Whether the woven parameter-palette gate published its selection slot. */
    private static boolean hostSelectionGateInstalled() {
        return HostSlotRegistry.containsKey(ParameterRowRepaintBridge.SELECTION_UPDATE_PROPERTY);
    }
    /** Runs on the shared host-read lane worker; never on the scheduler timer. */
    private void observeOnce() {
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
        }
        // No isHostPresent() gate: HostSnapshotSource implementations answer empty
        // when detached, so closing the last document/project must still be
        // observed as a transition to the empty selection, not skipped.
        final HostSnapshotSource.SdkDocumentObservation observed = source.observeSdkDocument();
        final long version = source.versionOfSdkDocument(observed);
        final SelectionProbe probe = probeOf(observed);
        // Commit and publication sit under the lifecycle monitor so close() is a
        // hard fence: a read finishing during teardown can neither commit nor
        // publish afterwards.
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            if (probe.equals(lastProbe) && version == lastProbeVersion) {
                return;
            }
            // Project identity is deliberately absent: it is permission-gated per plugin
            // and never participates in observed events (SelectionSummaries.observedIdentity).
            final SelectionSummary current = SelectionSummaries.observedIdentity(summaryOf(observed));
            // lastProbe is marked only after classification and the commit/publish
            // attempt complete — a failure here must not permanently suppress the
            // next observation of the same host state.
            SelectionObservation.commit(
                    observedSelection, new SelectionObservation(source, version, current), (previous, identity) -> {
                        eventBroker.publishRuntime(new SelectionChangedEvent(previous, identity));
                        final Optional<String> subjectId =
                                identity.selectedModelObjectIds().size() == 1
                                        ? Optional.of(identity.selectedModelObjectIds()
                                                .get(0)
                                                .value())
                                        : Optional.ofNullable(probe.documentId());
                        final CubismOperationEvent operationEvent = new CubismOperationEvent(
                                operationSequence.incrementAndGet(),
                                CubismOperation.CHANGE_SELECTION,
                                CubismOperationOrigin.HOST_UI,
                                subjectId,
                                Optional.empty());
                        eventBroker.publishRuntime(new CubismOperationLifecycleEvent.On(operationEvent));
                        eventBroker.publishRuntime(new CubismOperationLifecycleEvent.After(operationEvent, true));
                    });
            observeDocumentAndModelTransitions(probe);
            lastProbe = probe;
            lastProbeVersion = version;
        }
    }

    private SelectionProbe probeOf(final HostSnapshotSource.SdkDocumentObservation observed) {
        if (observed.host() == null) {
            final DocumentSnapshot document = observed.document();
            final Optional<ModelSnapshot> model = document == null ? Optional.empty() : document.model();
            final SelectionSnapshot selection = observed.selection() != null ? observed.selection() : EMPTY_SELECTION;
            return new SelectionProbe(
                    document == null ? null : document.documentId(),
                    document == null ? null : document.contentId().orElse(null),
                    model.map(ModelSnapshot::modelId).orElse(null),
                    selection.selectedObjectIds());
        }
        final HostSnapshotSource.Observation host = observed.host();
        final HostSnapshotSource.HostDocument document = host.document().orElse(null);
        final HostSnapshotSource.HostModel model = host.model().orElse(null);
        final HostSnapshotSource.HostSelection selection = host.selection();
        return new SelectionProbe(
                document == null ? null : document.documentId(),
                document == null ? null : document.contentId().orElse(null),
                model == null ? null : model.modelId(),
                selection == null ? List.of() : selection.selectedObjectIds());
    }

    private SelectionSummary summaryOf(final HostSnapshotSource.SdkDocumentObservation observed) {
        if (observed.host() == null) {
            final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
            final Optional<ModelSnapshot> model = document.flatMap(DocumentSnapshot::model);
            final SelectionSnapshot selection = observed.selection() != null ? observed.selection() : EMPTY_SELECTION;
            return SelectionSummaries.fromRuntimeSnapshot(new CubismRuntimeSnapshot(
                    Optional.empty(),
                    document,
                    model,
                    selection,
                    model.map(ModelSnapshot::objects).orElseGet(List::of),
                    model.map(ModelSnapshot::parameters).orElseGet(List::of),
                    model.map(ModelSnapshot::artMeshes).orElseGet(List::of),
                    model.map(ModelSnapshot::deformers).orElseGet(List::of)));
        }
        final HostSnapshotSource.Observation host = observed.host();
        return SelectionSummaries.fromRuntimeSnapshot(
                snapshots.runtime(Optional.empty(), host.document(), host.model(), host.selection()));
    }

    /**
     * Announces active-document identity switches, document reloads, and model reinitializations.
     *
     * <p>The first observation only establishes the baseline, so an initial value never reports a
     * transition. A transition to no document reports an empty identity, because closing the last
     * document really did change the active document.</p>
     */
    private void observeDocumentAndModelTransitions(final SelectionProbe probe) {
        final String documentId = probe.documentId();
        final String contentId = probe.contentId();
        final String modelId = probe.modelId();
        if (!documentBaselineEstablished) {
            documentBaselineEstablished = true;
            observedDocumentId = documentId;
            observedContentId = contentId;
            observedModelId = modelId;
            if (documentId != null) {
                lastNonNullDocumentId = documentId;
            }
            if (modelId != null) {
                lastNonNullModelId = modelId;
            }
            return;
        }
        final boolean documentChanged = !Objects.equals(observedDocumentId, documentId);
        final boolean sameContentReload = observedContentId != null
                && observedContentId.equals(contentId)
                && observedDocumentId != null
                && documentId != null
                && documentChanged;
        final boolean reappearedDocumentReload =
                observedDocumentId == null && documentId != null && documentId.equals(lastNonNullDocumentId);
        final boolean documentReloaded = sameContentReload || reappearedDocumentReload;

        final boolean replacedModel =
                observedModelId != null && modelId != null && !Objects.equals(observedModelId, modelId);
        final boolean reappearedModel =
                observedModelId == null && modelId != null && modelId.equals(lastNonNullModelId);
        final boolean modelReinitialized = !documentChanged && (replacedModel || reappearedModel);

        observedDocumentId = documentId;
        observedContentId = contentId;
        observedModelId = modelId;
        if (documentId != null) {
            lastNonNullDocumentId = documentId;
        }
        if (documentChanged) {
            lastNonNullModelId = modelId;
        } else if (modelId != null) {
            lastNonNullModelId = modelId;
        }

        if (documentChanged) {
            documentEvents.switchedDocument(
                    Optional.ofNullable(documentId).map(SelectionObservationPublisher::documentIdText),
                    Optional.of(DocumentKind.MODEL));
        }
        if (documentReloaded) {
            publishObservedOperation(CubismOperation.RELOAD_DOCUMENT, Optional.of(documentId));
        }
        if (modelReinitialized) {
            publishObservedOperation(CubismOperation.REINITIALIZE_MODEL, Optional.of(modelId));
        }
    }

    private void publishObservedOperation(final CubismOperation operation, final Optional<String> subjectId) {
        final CubismOperationEvent operationEvent = new CubismOperationEvent(
                operationSequence.incrementAndGet(),
                operation,
                CubismOperationOrigin.HOST_UI,
                subjectId,
                Optional.empty());
        try {
            eventBroker.publishRuntime(new CubismOperationLifecycleEvent.On(operationEvent));
            eventBroker.publishRuntime(new CubismOperationLifecycleEvent.After(operationEvent, true));
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Renders one observed document identity as event text. */
    private static String documentIdText(final String documentId) {
        return documentId;
    }

    @Override
    public void close() {
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            pendingObservation = false;
            windowListening = false;
            degradedInputListening = false;
        }
        reconcileAwtListeners();
        try {
            hostSelectionSignals.close();
        } catch (Exception failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Cheap raw host probe compared before any snapshot classification work runs. */
    private record SelectionProbe(String documentId, String contentId, String modelId, List<String> selectedObjectIds) {
        private SelectionProbe {
            selectedObjectIds = List.copyOf(Objects.requireNonNull(selectedObjectIds, "selectedObjectIds"));
        }
    }
}
