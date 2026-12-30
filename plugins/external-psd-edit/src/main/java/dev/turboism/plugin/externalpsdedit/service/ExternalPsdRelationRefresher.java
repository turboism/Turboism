package dev.turboism.plugin.externalpsdedit.service;

import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.closeTaskHandle;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdTargetResolver.uniqueRawForModelImages;

import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.Session;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.SessionKey;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.State;
import dev.turboism.plugin.externalpsdedit.ui.ExternalPsdEditUiFeedback;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.TextureSourceQuery;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskOutcomeStatus;
import dev.turboism.sdk.task.TaskSubmission;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Coalesced single-shot relation refresh coordinator for live external PSD edit sessions. */
final class ExternalPsdRelationRefresher {

    @FunctionalInterface
    interface SessionInvalidator {
        void invalidateIfAtTransition(Session session, long expectedVersion, String reason);
    }

    private final PluginContext context;
    private final ExternalPsdEditUiFeedback ui;
    private final Map<SessionKey, Session> sessions;
    private final AtomicLong taskSequence;
    private final BooleanSupplier isStopped;
    private final Function<Set<dev.turboism.sdk.cubism.id.ArtMeshId>, TextureSourceQuery> querySupplier;
    private final SessionInvalidator invalidator;

    private long lifecycleEpoch;
    private boolean refreshInFlight;
    private boolean refreshPending;
    private long refreshHandleEpoch = -1L;
    private TaskHandle refreshHandle;

    ExternalPsdRelationRefresher(
            final PluginContext context,
            final ExternalPsdEditUiFeedback ui,
            final Map<SessionKey, Session> sessions,
            final AtomicLong taskSequence,
            final BooleanSupplier isStopped,
            final Function<Set<dev.turboism.sdk.cubism.id.ArtMeshId>, TextureSourceQuery> querySupplier,
            final SessionInvalidator invalidator) {
        this.context = context;
        this.ui = ui;
        this.sessions = sessions;
        this.taskSequence = taskSequence;
        this.isStopped = isStopped;
        this.querySupplier = querySupplier;
        this.invalidator = invalidator;
    }

    /**
     * Triggers one coalesced, single-shot relation refresh when live refresh-candidate sessions
     * exist. Overlapping lifecycle events set a pending flag so at most one refresh runs at a time
     * and one trailing refresh observes the latest state.
     */
    void requestRelationRefresh() {
        final long epoch;
        synchronized (sessions) {
            if (isStopped.getAsBoolean() || !hasRefreshCandidatesLocked()) {
                return;
            }
            if (refreshInFlight) {
                refreshPending = true;
                return;
            }
            refreshInFlight = true;
            refreshPending = false;
            epoch = lifecycleEpoch;
        }
        submitRelationRefresh(epoch);
    }

    TaskHandle resetForStopLocked() {
        lifecycleEpoch++;
        refreshInFlight = false;
        refreshPending = false;
        refreshHandleEpoch = -1L;
        final TaskHandle handle = refreshHandle;
        refreshHandle = null;
        return handle;
    }

    void stopRefreshIfNoLiveSessions() {
        final TaskHandle handle;
        synchronized (sessions) {
            if (isStopped.getAsBoolean() || hasRefreshCandidatesLocked()) {
                return;
            }
            handle = resetForStopLocked();
        }
        closeTaskHandle(handle);
    }

    private void submitRelationRefresh(final long epoch) {
        final TaskSubmission submission;
        try {
            submission = context.tasks()
                    .submit(new PluginTaskRequest(
                            new TaskId("external-psd-edit.refresh." + taskSequence.incrementAndGet()),
                            PluginTaskKind.COMPUTE,
                            PluginTaskPriority.NORMAL,
                            cancellation -> refreshRelations(epoch, cancellation)));
        } catch (RuntimeException failure) {
            clearPendingRefreshSubmission(epoch);
            reportRefreshUnavailable(
                    epoch, "scheduler threw " + failure.getClass().getSimpleName());
            return;
        }
        if (submission == null || !submission.accepted()) {
            clearPendingRefreshSubmission(epoch);
            if (submission != null) {
                closeTaskHandle(submission.handle());
            }
            final String reason = submission == null
                    ? "scheduler returned no submission"
                    : "scheduler rejected " + submission.rejectionReason().orElse(null);
            reportRefreshUnavailable(epoch, reason);
            return;
        }

        final TaskHandle handle = submission.handle();
        boolean retained;
        synchronized (sessions) {
            retained = !isStopped.getAsBoolean() && lifecycleEpoch == epoch && refreshInFlight && refreshHandle == null;
            if (retained) {
                refreshHandle = handle;
                refreshHandleEpoch = epoch;
            }
        }
        if (!retained) {
            closeTaskHandle(handle);
            return;
        }
        try {
            handle.completion().whenComplete((outcome, failure) -> onRefreshTerminal(epoch, handle, outcome, failure));
        } catch (RuntimeException completionUnavailable) {
            synchronized (sessions) {
                if (refreshHandle == handle && refreshHandleEpoch == epoch) {
                    refreshHandle = null;
                    refreshHandleEpoch = -1L;
                    refreshInFlight = false;
                    refreshPending = false;
                }
            }
            closeTaskHandle(handle);
            reportRefreshUnavailable(epoch, "completion unavailable");
        }
    }

    private void clearPendingRefreshSubmission(final long epoch) {
        synchronized (sessions) {
            if (lifecycleEpoch == epoch && refreshHandle == null) {
                refreshInFlight = false;
                refreshPending = false;
            }
        }
    }

    private void onRefreshTerminal(
            final long epoch, final TaskHandle handle, final TaskOutcome outcome, final Throwable failure) {
        final boolean succeeded = failure == null && outcome != null && outcome.status() == TaskOutcomeStatus.SUCCEEDED;
        final boolean current;
        boolean dispatchTrailing = false;
        synchronized (sessions) {
            current = refreshHandle == handle && refreshHandleEpoch == epoch;
            if (current) {
                refreshHandle = null;
                refreshHandleEpoch = -1L;
                if (succeeded
                        && !isStopped.getAsBoolean()
                        && lifecycleEpoch == epoch
                        && refreshPending
                        && hasRefreshCandidatesLocked()) {
                    refreshPending = false;
                    dispatchTrailing = true;
                } else {
                    refreshInFlight = false;
                    refreshPending = false;
                }
            }
        }
        if (!current) {
            return;
        }
        closeTaskHandle(handle);
        if (isStopped.getAsBoolean() || lifecycleEpoch != epoch) {
            return;
        }
        if (dispatchTrailing) {
            submitRelationRefresh(epoch);
            return;
        }
        if (!succeeded) {
            reportRefreshUnavailable(
                    epoch,
                    failure == null && outcome != null
                            ? "refresh task ended " + outcome.status()
                            : "refresh task ended unexpectedly");
        }
    }

    private void reportRefreshUnavailable(final long epoch, final String reason) {
        synchronized (sessions) {
            if (isStopped.getAsBoolean() || lifecycleEpoch != epoch || !hasLiveSessionsLocked()) {
                return;
            }
        }
        ui.notifyStatus(
                "external-psd-edit.error.refresh-unavailable",
                "ERROR",
                ui.format("external-psd-edit.error.refresh-unavailable", reason));
    }

    private void refreshRelations(final long epoch, final CancellationToken cancellation) {
        if (cancellation.isCancellationRequested()) {
            return;
        }
        final List<Session> snapshot;
        final Map<Session, Long> sampledVersions = new LinkedHashMap<>();
        synchronized (sessions) {
            if (isStopped.getAsBoolean() || lifecycleEpoch != epoch) {
                return;
            }
            snapshot = sessions.values().stream()
                    .filter(Session::isRefreshCandidate)
                    .toList();
            for (final Session session : snapshot) {
                sampledVersions.put(session, session.transitionVersion());
            }
        }
        if (snapshot.isEmpty()) {
            stopRefreshIfNoLiveSessions();
            return;
        }

        final CubismModel model;
        final TextureSourcesSnapshot relations;
        try {
            model = context.cubism().model().active();
            relations = model.textures().sources(querySupplier.apply(Set.of()));
        } catch (RuntimeException unavailable) {
            for (final Session session : snapshot) {
                pauseForRelationRefresh(session, sampledVersions.get(session), "relation read unavailable");
            }
            return;
        }
        if (!relations.isAvailable()) {
            for (final Session session : snapshot) {
                pauseForRelationRefresh(session, sampledVersions.get(session), "relations unavailable");
            }
            return;
        }

        final Map<Session, RawImageId> resolved = new LinkedHashMap<>();
        final List<Session> stale = new ArrayList<>();
        final List<Session> unavailable = new ArrayList<>();
        for (final Session session : snapshot) {
            final long sampledVersion = sampledVersions.get(session);
            if (!session.isAtTransition(sampledVersion) || session.hasNativeInFlight()) {
                continue;
            }
            if (!session.matchesContext(relations.binding(), model.id(), relations.generation())) {
                stale.add(session);
                continue;
            }
            final Optional<RawImageId> raw = uniqueRawForModelImages(relations, session.key.modelImageIds());
            if (raw.isEmpty()) {
                unavailable.add(session);
            } else {
                resolved.put(session, raw.orElseThrow());
            }
        }
        for (final Session session : stale) {
            invalidator.invalidateIfAtTransition(
                    session, sampledVersions.get(session), "relation refresh found a changed document or model");
        }
        for (final Session session : unavailable) {
            pauseForRelationRefresh(
                    session, sampledVersions.get(session), "model-image relation is missing or ambiguous");
        }

        final Map<RawImageId, List<Session>> byRaw = new LinkedHashMap<>();
        for (final Map.Entry<Session, RawImageId> entry : resolved.entrySet()) {
            byRaw.computeIfAbsent(entry.getValue(), ignored -> new ArrayList<>())
                    .add(entry.getKey());
        }
        for (final Map.Entry<RawImageId, List<Session>> entry : byRaw.entrySet()) {
            final List<Session> stable = entry.getValue().stream()
                    .filter(session -> session.isAtTransition(sampledVersions.get(session)))
                    .toList();
            if (stable.size() > 1) {
                for (final Session session : stable) {
                    pauseForRelationRefresh(
                            session,
                            sampledVersions.get(session),
                            "multiple live sessions resolve the same raw image "
                                    + entry.getKey().value());
                }
            }
        }
        for (final Map.Entry<RawImageId, List<Session>> entry : byRaw.entrySet()) {
            final List<Session> stable = entry.getValue().stream()
                    .filter(session -> session.isAtTransition(sampledVersions.get(session)))
                    .toList();
            if (stable.size() != 1) {
                continue;
            }
            final Session session = stable.get(0);
            session.recordObservedRaw(entry.getKey(), relations.revision(), sampledVersions.get(session));
        }
    }

    private void pauseForRelationRefresh(final Session session, final long expectedVersion, final String reason) {
        final boolean paused;
        synchronized (session) {
            paused = session.isLive()
                    && session.transitionVersion == expectedVersion
                    && session.inFlightRevision == null
                    && session.state != State.PAUSED;
            if (paused) {
                session.pendingRevision = null;
                session.transitionVersion++;
                session.state = State.PAUSED;
            }
        }
        if (paused) {
            ui.notifyStatus(
                    "external-psd-edit.status.paused-reason",
                    "ERROR",
                    ui.format(
                            "external-psd-edit.status.paused-reason",
                            session.rawImageId().value(),
                            reason));
        }
    }

    private boolean hasLiveSessionsLocked() {
        return sessions.values().stream().anyMatch(Session::isLive);
    }

    private boolean hasRefreshCandidatesLocked() {
        return sessions.values().stream().anyMatch(Session::isRefreshCandidate);
    }
}
