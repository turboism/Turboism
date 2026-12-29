package dev.turboism.plugin.externalpsdedit.service;

import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.closeTaskHandle;
import static dev.turboism.plugin.externalpsdedit.model.ExternalPsdTargetResolver.suppliedRelationsMatch;

import dev.turboism.plugin.externalpsdedit.model.ExternalPsdCoverageDiagnostics;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.ResolvedTarget;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.RevisionTask;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.Session;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.State;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.TargetResolution;
import dev.turboism.plugin.externalpsdedit.ui.ExternalPsdEditUiFeedback;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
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
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Coordinates observed PSD save revisions into Cubism native explicit-target replacements. */
final class ExternalPsdReplacementCoordinator {

    private final PluginContext context;
    private final ExternalPsdEditUiFeedback ui;
    private final AtomicLong taskSequence;
    private final Function<Session, TargetResolution> targetResolver;
    private final BiConsumer<Session, String> invalidator;

    ExternalPsdReplacementCoordinator(
            final PluginContext context,
            final ExternalPsdEditUiFeedback ui,
            final AtomicLong taskSequence,
            final Function<Session, TargetResolution> targetResolver,
            final BiConsumer<Session, String> invalidator) {
        this.context = context;
        this.ui = ui;
        this.taskSequence = taskSequence;
        this.targetResolver = targetResolver;
        this.invalidator = invalidator;
    }

    void onSave(final Session session, final PsdFileRevision revision) {
        boolean dispatch;
        synchronized (session) {
            if (!session.acceptsSaves() || session.isConsumed(revision)) {
                return;
            }
            if (session.inFlightRevision != null) {
                if (!Objects.equals(session.inFlightRevision, revision)
                        && !Objects.equals(session.pendingRevision, revision)) {
                    session.pendingRevision = revision;
                }
                return;
            }
            session.inFlightRevision = revision;
            session.inFlightTask = new RevisionTask(revision);
            session.transitionVersion++;
            dispatch = true;
        }
        if (dispatch) {
            submitRevision(session, revision);
        }
    }

    private void submitRevision(final Session session, final PsdFileRevision revision) {
        final RevisionTask task;
        synchronized (session) {
            if (!session.isLive() || !session.isInFlight(revision) || session.inFlightTask == null) {
                return;
            }
            task = session.inFlightTask;
        }
        final TaskSubmission submission;
        try {
            submission = context.tasks()
                    .submit(new PluginTaskRequest(
                            new TaskId("external-psd-edit.import." + taskSequence.incrementAndGet()),
                            PluginTaskKind.COMPUTE,
                            PluginTaskPriority.NORMAL,
                            cancellation -> importSave(session, revision, task, cancellation)));
        } catch (RuntimeException schedulerFailure) {
            failTaskBeforeNative(
                    session,
                    task,
                    "scheduler threw " + schedulerFailure.getClass().getSimpleName(),
                    true);
            return;
        }
        if (submission == null || !submission.accepted()) {
            if (submission != null) {
                closeTaskHandle(submission.handle());
            }
            failTaskBeforeNative(
                    session,
                    task,
                    submission == null
                            ? "scheduler returned no submission"
                            : "scheduler rejected "
                                    + submission.rejectionReason().orElse(null),
                    true);
            return;
        }

        final TaskHandle handle = submission.handle();
        final boolean current;
        synchronized (session) {
            current = session.isLive() && session.inFlightTask == task && session.isInFlight(revision);
        }
        if (!current) {
            closeTaskHandle(handle);
            return;
        }
        if (task.attachHandle(handle)) {
            closeTaskHandle(handle);
            return;
        }
        try {
            handle.completion().whenComplete((outcome, failure) -> onTaskTerminal(session, task, outcome, failure));
        } catch (RuntimeException completionUnavailable) {
            failTaskBeforeNative(session, task, "task completion unavailable", true);
            closeTaskHandle(handle);
        }
    }

    private void importSave(
            final Session session,
            final PsdFileRevision revision,
            final RevisionTask task,
            final CancellationToken cancellation) {
        synchronized (session) {
            if (!session.acceptsSaves() || !session.isInFlight(revision)) {
                return;
            }
        }
        if (cancellation.isCancellationRequested()) {
            return;
        }
        final TargetResolution resolution = targetResolver.apply(session);
        if (resolution.target().isEmpty()) {
            invalidator.accept(session, resolution.reason());
            return;
        }
        final ResolvedTarget target = resolution.target().orElseThrow();
        final PsdEditFile file;
        synchronized (session) {
            if (!session.acceptsSaves() || !session.isInFlight(revision)) {
                return;
            }
            file = session.file;
        }
        if (cancellation.isCancellationRequested() || !task.beginNativeDispatch()) {
            return;
        }
        try {
            target.model()
                    .textures()
                    .replaceRawImagePsd(target.rawImageId(), file, revision)
                    .whenComplete((result, failure) ->
                            onReplaceComplete(session, revision, target.rawImageId(), result, failure));
        } catch (RuntimeException failure) {
            onReplaceComplete(session, revision, target.rawImageId(), null, failure);
        }
    }

    private void onTaskTerminal(
            final Session session, final RevisionTask task, final TaskOutcome outcome, final Throwable failure) {
        final boolean beforeNative = task.markTerminal();
        if (!beforeNative) {
            closeTaskHandle(task.handle());
            return;
        }
        final String diagnostic = failure == null && outcome != null
                ? "task ended " + outcome.status()
                : failure == null ? "task ended without an outcome" : failure.getMessage();
        final boolean ordinaryFailure = outcome != null && outcome.status() == TaskOutcomeStatus.FAILED;
        failTaskBeforeNative(session, task, diagnostic, !ordinaryFailure);
        closeTaskHandle(task.handle());
    }

    private void failTaskBeforeNative(
            final Session session, final RevisionTask task, final String diagnostic, final boolean pause) {
        final PsdFileRevision pending;
        if (task.nativeDispatched()) {
            return;
        }
        synchronized (session) {
            if (!session.isLive() || session.inFlightTask != task || !session.isInFlight(task.revision())) {
                return;
            }
            session.inFlightRevision = null;
            session.inFlightTask = null;
            session.transitionVersion++;
            pending = pause ? null : session.pendingRevision;
            session.pendingRevision = null;
            if (pause) {
                session.state = State.PAUSED;
            } else if (pending != null && session.acceptsSaves()) {
                session.inFlightRevision = pending;
                session.inFlightTask = new RevisionTask(pending);
            }
        }
        if (pause) {
            ui.notifyStatus(
                    "external-psd-edit.status.paused-reason",
                    "ERROR",
                    ui.format(
                            "external-psd-edit.status.paused-reason",
                            session.rawImageId().value(),
                            diagnostic));
        } else {
            ui.notifyStatus(
                    "external-psd-edit.error.replace-failed",
                    "ERROR",
                    ui.format(
                            "external-psd-edit.error.replace-failed",
                            session.rawImageId().value() + " (" + diagnostic + ")"));
        }
        if (pending != null) {
            submitRevision(session, pending);
        }
    }

    private void onReplaceComplete(
            final Session session,
            final PsdFileRevision revision,
            final RawImageId requestedRaw,
            final PsdReplaceResult result,
            final Throwable failure) {
        synchronized (session) {
            if (!session.isLive() || !session.isInFlight(revision)) {
                return;
            }
        }
        if (failure != null || result == null) {
            finishFailedReplacement(session, revision, failure == null ? "no result" : failure.getMessage(), true);
            return;
        }
        switch (result.status()) {
            case APPLIED -> finishAppliedReplacement(session, revision, requestedRaw, result);
            case PARTIAL_FAILURE -> finishFailedReplacement(session, revision, result.diagnostic(), true);
            case FAILED -> finishFailedReplacement(session, revision, result.diagnostic(), false);
            case STALE_TARGET, REJECTED, UNAVAILABLE ->
                invalidator.accept(session, "replace " + result.status() + ": " + result.diagnostic());
        }
    }

    private void finishAppliedReplacement(
            final Session session,
            final PsdFileRevision revision,
            final RawImageId requestedRaw,
            final PsdReplaceResult result) {
        if (!requestedRaw.equals(result.before())) {
            pauseAfterUnverifiedReplacement(
                    session, revision, "native before identity changed from " + requestedRaw.value());
            return;
        }
        if (result.consumedRevision().isEmpty()
                || !Objects.equals(result.consumedRevision().orElseThrow(), revision)) {
            pauseAfterUnverifiedReplacement(
                    session, revision, "native consumed revision does not match the in-flight revision");
            return;
        }
        final TargetResolution resolution = targetResolver.apply(session);
        if (resolution.target().isEmpty()) {
            invalidator.accept(session, "post-replace relation unavailable: " + resolution.reason());
            return;
        }
        final ResolvedTarget target = resolution.target().orElseThrow();
        final RawImageId observedAfter = result.after().orElse(null);
        if (observedAfter == null
                || !observedAfter.equals(target.rawImageId())
                || target.relations().rawImage(observedAfter).isEmpty()
                || (result.relations().isPresent()
                        && !suppliedRelationsMatch(session, result.relations().orElseThrow(), observedAfter))) {
            pauseAfterUnverifiedReplacement(
                    session, revision, "native after does not match the fresh model-image relation");
            return;
        }

        final PsdFileRevision pending;
        synchronized (session) {
            if (!session.isLive() || !session.isInFlight(revision)) {
                return;
            }
            session.currentRawImageId = target.rawImageId();
            session.observedRelationRevision = target.relations().revision();
            session.lastConsumedRevision = revision;
            session.inFlightRevision = null;
            session.inFlightTask = null;
            session.transitionVersion++;
            pending = session.pendingRevision;
            session.pendingRevision = null;
            if (pending != null && session.acceptsSaves()) {
                session.inFlightRevision = pending;
                session.inFlightTask = new RevisionTask(pending);
            }
        }
        ExternalPsdCoverageDiagnostics.notifyAppliedAndReport(
                context,
                ui::notifyStatus,
                ui::format,
                target.model(),
                target.relations(),
                session.key.modelImageIds(),
                requestedRaw,
                target.rawImageId(),
                result);
        if (pending != null) {
            synchronized (session) {
                if (!session.isInFlight(pending)) {
                    return;
                }
            }
            submitRevision(session, pending);
        }
    }

    private void finishFailedReplacement(
            final Session session, final PsdFileRevision revision, final String diagnostic, final boolean pause) {
        final PsdFileRevision pending;
        synchronized (session) {
            if (!session.isLive() || !session.isInFlight(revision)) {
                return;
            }
            session.inFlightRevision = null;
            session.inFlightTask = null;
            session.transitionVersion++;
            pending = pause ? null : session.pendingRevision;
            session.pendingRevision = null;
            if (pause) {
                session.state = State.PAUSED;
            } else if (pending != null && session.acceptsSaves()) {
                session.inFlightRevision = pending;
                session.inFlightTask = new RevisionTask(pending);
            }
        }
        if (pause) {
            ui.notifyStatus(
                    "external-psd-edit.status.paused-partial",
                    "ERROR",
                    ui.format(
                            "external-psd-edit.status.paused-partial",
                            session.rawImageId().value(),
                            diagnostic));
        } else {
            ui.notifyStatus(
                    "external-psd-edit.error.replace-failed",
                    "ERROR",
                    ui.format(
                            "external-psd-edit.error.replace-failed",
                            session.rawImageId().value() + " (" + diagnostic + ")"));
        }
        if (pending != null) {
            submitRevision(session, pending);
        }
    }

    private void pauseAfterUnverifiedReplacement(
            final Session session, final PsdFileRevision revision, final String reason) {
        synchronized (session) {
            if (!session.isLive() || !session.isInFlight(revision)) {
                return;
            }
            session.inFlightRevision = null;
            session.inFlightTask = null;
            session.pendingRevision = null;
            session.transitionVersion++;
            session.state = State.PAUSED;
        }
        ui.notifyStatus(
                "external-psd-edit.status.paused-partial",
                "ERROR",
                ui.format(
                        "external-psd-edit.status.paused-partial",
                        session.rawImageId().value(),
                        reason));
    }
}
