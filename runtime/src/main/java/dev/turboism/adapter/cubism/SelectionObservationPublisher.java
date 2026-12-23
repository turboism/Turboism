package dev.turboism.adapter.cubism;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.hostread.SharedAsyncHostReadLane;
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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Session-owned, query-independent, strictly event-driven publisher of {@link SelectionChangedEvent}.
 *
 * <p>The publisher owns zero timers and zero polling loops. Observations are triggered exclusively
 * by push invalidation signals through {@link #requestObservation()} (plus one initial baseline
 * observation when subscriber demand transitions from {@code false} to {@code true}). Signals
 * arriving on the Swing EDT are coalesced and deferred via {@link SwingUtilities#invokeLater} so
 * Cubism finishes its outer update envelope before the snapshot read runs on the bounded serialized
 * {@link SharedAsyncHostReadLane}. Bursts arriving while a read is already in flight coalesce via
 * an {@link AtomicBoolean} pending flag so at most one physical observation runs at a time.</p>
 *
 * <p>Each completed observation commits through the runtime-owned baseline
 * ({@link RuntimeEventBroker#observationBaseline}) shared with the query path, via
 * {@link SelectionObservation#commit}: identical state observed through either path never
 * produces duplicate events, the first observation only establishes the baseline, and a
 * strictly older same-source revision cannot regress a newer committed baseline. The observed
 * identity excludes {@code activeProjectId} — see {@link SelectionSummaries#observedIdentity}.</p>
 *
 * <p>Demand gating: observations run only while the broker reports at least one active
 * subscription capable of receiving selection, document-switch, or operation lifecycle events.
 * {@link #close()} stops all future observations for session teardown and fences any in-flight
 * read from committing or publishing afterwards.</p>
 */
public final class SelectionObservationPublisher implements AutoCloseable {

    private static final SelectionSnapshot EMPTY_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final HostSnapshotSource source;
    private final SharedAsyncHostReadLane hostReads;
    private final RuntimeEventBroker eventBroker;
    private final AtomicReference<SelectionObservation> observedSelection;
    private final Object lifecycle = new Object();
    private final ImmutableSnapshotFactory snapshots = new ImmutableSnapshotFactory();
    private final AtomicBoolean readInFlight = new AtomicBoolean();
    private final AtomicBoolean pending = new AtomicBoolean();
    private final AtomicBoolean edtFlushScheduled = new AtomicBoolean();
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
    private boolean demandActive;
    private boolean closed;

    public SelectionObservationPublisher(
            final HostSnapshotSource source,
            final SharedAsyncHostReadLane hostReads,
            final RuntimeEventBroker eventBroker,
            final AtomicReference<SelectionObservation> observedSelection) {
        this.source = Objects.requireNonNull(source, "source");
        this.hostReads = Objects.requireNonNull(hostReads, "hostReads");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.observedSelection = Objects.requireNonNull(observedSelection, "observedSelection");
        this.eventBroker.addSubscriptionDemandListener(this::onSubscriptionDemand);
        this.documentEvents.attachEventBroker(this.eventBroker);
    }

    /**
     * Re-evaluates demand and triggers one initial baseline observation when demand transitions
     * from {@code false} to {@code true}. Idempotent; performs no further observations until a
     * host invalidation signal arrives via {@link #requestObservation()}.
     */
    public void signalDemand() {
        final boolean becameActive;
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            if (!hasDemand()) {
                demandActive = false;
                return;
            }
            if (demandActive) {
                return;
            }
            demandActive = true;
            becameActive = true;
        }
        if (becameActive) {
            requestObservation();
        }
    }

    /**
     * Requests one coalesced host observation on {@link SharedAsyncHostReadLane}.
     *
     * <p>When invoked on the Swing EDT (for example from a verified host hook or view listener),
     * the handoff is coalesced and deferred via {@link SwingUtilities#invokeLater} so Cubism
     * completes its outer update envelope before the snapshot read executes. Calls while no
     * subscriber has demand or after {@link #close()} are cheap no-ops.</p>
     */
    public void requestObservation() {
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            if (!hasDemand()) {
                demandActive = false;
                return;
            }
            demandActive = true;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            if (edtFlushScheduled.compareAndSet(false, true)) {
                SwingUtilities.invokeLater(() -> {
                    edtFlushScheduled.set(false);
                    enqueueObservation();
                });
            }
            return;
        }
        enqueueObservation();
    }

    private void onSubscriptionDemand(final Class<?> subscribedType) {
        if (subscribedType.isAssignableFrom(SelectionChangedEvent.class)
                || subscribedType.isAssignableFrom(ProjectDocumentLifecycleEvent.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.On.class)
                || subscribedType.isAssignableFrom(CubismOperationLifecycleEvent.After.class)) {
            signalDemand();
        }
    }

    /** Activates observation when any plugin subscribes to selection, document-switch, or operation events. */
    private boolean hasDemand() {
        return eventBroker.hasObserversFor(SelectionChangedEvent.class)
                || eventBroker.hasObserversFor(ProjectDocumentLifecycleEvent.class)
                || eventBroker.hasObserversFor(CubismOperationLifecycleEvent.On.class)
                || eventBroker.hasObserversFor(CubismOperationLifecycleEvent.After.class);
    }

    private void enqueueObservation() {
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            if (!hasDemand()) {
                demandActive = false;
                return;
            }
        }
        pending.set(true);
        dispatchIfPending();
    }

    private void dispatchIfPending() {
        while (true) {
            synchronized (lifecycle) {
                if (closed || !hasDemand()) {
                    pending.set(false);
                    if (!closed) {
                        demandActive = false;
                    }
                    return;
                }
            }
            if (!readInFlight.compareAndSet(false, true)) {
                // Another physical read is running; it will re-check pending in its finally block.
                return;
            }
            if (!pending.compareAndSet(true, false)) {
                readInFlight.set(false);
                if (pending.get()) {
                    continue;
                }
                return;
            }
            if (!hostReads.offerSessionObservation(this::observeSafely)) {
                readInFlight.set(false);
                return;
            }
            return;
        }
    }

    private void observeSafely() {
        try {
            observeOnce();
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // A detached or mid-transition host must not kill the observer;
            // the next host invalidation signal will observe the settled state.
        } finally {
            readInFlight.set(false);
            if (pending.get()) {
                dispatchIfPending();
            }
        }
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
            demandActive = false;
        }
        pending.set(false);
        edtFlushScheduled.set(false);
    }

    /** Cheap raw host probe compared before any snapshot classification work runs. */
    private record SelectionProbe(String documentId, String contentId, String modelId, List<String> selectedObjectIds) {
        private SelectionProbe {
            selectedObjectIds = List.copyOf(Objects.requireNonNull(selectedObjectIds, "selectedObjectIds"));
        }
    }
}
