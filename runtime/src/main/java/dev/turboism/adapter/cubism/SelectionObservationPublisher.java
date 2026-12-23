package dev.turboism.adapter.cubism;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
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
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Session-owned, query-independent publisher of {@link SelectionChangedEvent}.
 *
 * <p>The publisher schedules a fixed {@link #DEFAULT_INTERVAL interval} tick on the shared
 * {@link RuntimeScheduler} — no thread is created per subscription. A tick never touches the
 * host itself: it dispatches one observation onto the bounded serialized
 * {@link SharedAsyncHostReadLane} every plugin-scoped host read already uses, so a slow or
 * unresponsive host read cannot stall unrelated runtime timers or session close. At most one
 * physical observation is in flight at any time; a lane that is saturated or closed simply
 * skips the interval.</p>
 *
 * <p>Each completed observation commits through the runtime-owned baseline
 * ({@link RuntimeEventBroker#observationBaseline}) shared with the query path, via
 * {@link SelectionObservation#commit}: identical state observed through either path never
 * produces duplicate events, the first observation only establishes the baseline, and a
 * strictly older same-source revision cannot regress a newer committed baseline. The observed
 * identity excludes {@code activeProjectId} — see {@link SelectionSummaries#observedIdentity}.</p>
 *
 * <p>Demand gating: the poll chain runs only while the broker reports at least one active
 * subscription capable of receiving {@link SelectionChangedEvent}. When the last subscription
 * closes the chain parks itself; a later subscription re-activates it through
 * {@link #signalDemand()}, which the broker invokes from its subscription-demand hook.
 * {@link #close()} stops the loop for session teardown and fences any in-flight read from
 * committing or publishing afterwards.</p>
 */
public final class SelectionObservationPublisher implements AutoCloseable {

    /** Fixed interval between completed observations while demand exists. */
    public static final Duration DEFAULT_INTERVAL = Duration.ofMillis(250);

    private static final SelectionSnapshot EMPTY_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final HostSnapshotSource source;
    private final SharedAsyncHostReadLane hostReads;
    private final RuntimeScheduler scheduler;
    private final RuntimeEventBroker eventBroker;
    private final AtomicReference<SelectionObservation> observedSelection;
    private final Duration interval;
    private final Object lifecycle = new Object();
    private final ImmutableSnapshotFactory snapshots = new ImmutableSnapshotFactory();
    private final AtomicBoolean readInFlight = new AtomicBoolean();
    private final dev.turboism.adapter.cubism.lifecycle.ProjectDocumentLifecycleEvents documentEvents =
            new dev.turboism.adapter.cubism.lifecycle.ProjectDocumentLifecycleEvents();
    private final AtomicLong operationSequence = new AtomicLong();
    private String observedDocumentId;
    private String observedContentId;
    private String observedModelId;
    private String lastNonNullDocumentId;
    private String lastNonNullModelId;
    private boolean documentBaselineEstablished;

    private RuntimeTimerHandle pendingTimer;
    private SelectionProbe lastProbe;
    private long lastProbeVersion = -1L;
    private boolean closed;

    public SelectionObservationPublisher(
            final HostSnapshotSource source,
            final SharedAsyncHostReadLane hostReads,
            final RuntimeScheduler scheduler,
            final RuntimeEventBroker eventBroker,
            final AtomicReference<SelectionObservation> observedSelection) {
        this(source, hostReads, scheduler, eventBroker, observedSelection, DEFAULT_INTERVAL);
    }

    SelectionObservationPublisher(
            final HostSnapshotSource source,
            final SharedAsyncHostReadLane hostReads,
            final RuntimeScheduler scheduler,
            final RuntimeEventBroker eventBroker,
            final AtomicReference<SelectionObservation> observedSelection,
            final Duration interval) {
        this.source = Objects.requireNonNull(source, "source");
        this.hostReads = Objects.requireNonNull(hostReads, "hostReads");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.observedSelection = Objects.requireNonNull(observedSelection, "observedSelection");
        this.interval = Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        this.eventBroker.addSubscriptionDemandListener(this::onSubscriptionDemand);
        this.documentEvents.attachEventBroker(this.eventBroker);
    }

    /**
     * Re-evaluates demand and starts the poll chain when subscriptions exist. Idempotent;
     * invoked when a relevant subscription is added and once at session wiring time.
     */
    public void signalDemand() {
        synchronized (lifecycle) {
            if (closed || pendingTimer != null || readInFlight.get() || !hasDemand()) {
                return;
            }
            scheduleNext();
        }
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

    private void scheduleNext() {
        final RuntimeTimerSubmission submission = scheduler.schedule(interval, this::tick);
        if (submission.accepted()) {
            pendingTimer = submission.handle();
        }
        // A rejected submission (closed scheduler / exhausted timer budget) leaves
        // pendingTimer null: the loop stays parked until the next demand signal.
    }

    private void tick() {
        synchronized (lifecycle) {
            pendingTimer = null;
            if (closed || !hasDemand()) {
                // Park: no active subscription can receive the event. The next
                // relevant subscription re-arms the loop via signalDemand().
                return;
            }
        }
        dispatchObservation();
    }

    private void dispatchObservation() {
        if (!readInFlight.compareAndSet(false, true)) {
            // The previous read has not finished; wait one interval rather than
            // queueing host work — the lane serializes anyway.
            armNext();
            return;
        }
        if (!hostReads.offerSessionObservation(this::observeSafely)) {
            readInFlight.set(false);
            armNext();
        }
    }

    private void observeSafely() {
        try {
            observeOnce();
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // A detached or mid-transition host must not kill the observer;
            // the probe retries on the next interval.
        } finally {
            readInFlight.set(false);
            armNext();
        }
    }

    private void armNext() {
        synchronized (lifecycle) {
            if (closed || pendingTimer != null || !hasDemand()) {
                return;
            }
            scheduleNext();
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
        final RuntimeTimerHandle timer;
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            timer = pendingTimer;
            pendingTimer = null;
        }
        if (timer != null) {
            timer.cancel();
        }
    }

    /** Cheap raw host probe compared before any snapshot classification work runs. */
    private record SelectionProbe(String documentId, String contentId, String modelId, List<String> selectedObjectIds) {
        private SelectionProbe {
            selectedObjectIds = List.copyOf(Objects.requireNonNull(selectedObjectIds, "selectedObjectIds"));
        }
    }
}
