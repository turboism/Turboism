package dev.turboism.plugin.acp.session;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Coordinates turn checkpoint capture, invalidation, confirmation, and batched undo/redo moves. */
final class AcpTurnCheckpointCoordinator {

    private static final int INITIAL_MOVE_BATCH_SIZE = 2;
    private static final int MAX_MOVE_BATCH_SIZE = 8;
    private static final long MOVE_BATCH_BUDGET_NANOS = Duration.ofMillis(32).toNanos();

    private final AcpChatController controller;

    AcpTurnCheckpointCoordinator(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void refreshTurnCheckpoints() {
        if (controller.closed.get() || controller.navigatingHistory.get()) return;
        final boolean hasCheckpoints;
        synchronized (controller.stateLock) {
            hasCheckpoints = !controller.activeCheckpoints.isEmpty();
        }
        if (!hasCheckpoints) return;
        if (!controller.checkpointRefreshQueued.compareAndSet(false, true)) return;
        if (!controller.submit(() -> {
            controller.checkpointRefreshQueued.set(false);
            if (controller.closed.get() || controller.navigatingHistory.get()) return;
            final CubismHistory cubismHistory = historyProvider();
            final HistorySnapshot current = captureHistorySnapshotSafely();
            publishTurnCheckpointStates(cubismHistory, current);
        })) {
            controller.checkpointRefreshQueued.set(false);
        }
    }

    void invokeTurnCheckpoint(final String checkpointId) {
        if (controller.closed.get() || controller.prompting || checkpointId == null || checkpointId.isBlank()) return;
        controller.submit(() -> invokeTurnCheckpointNow(checkpointId));
    }

    private void invokeTurnCheckpointNow(final String checkpointId) {
        if (controller.closed.get() || controller.prompting) return;
        final TurnCheckpoint checkpoint;
        synchronized (controller.stateLock) {
            checkpoint = controller.activeCheckpoints.get(checkpointId);
        }
        if (checkpoint == null) return;
        if (!controller.navigatingHistory.compareAndSet(false, true)) return;
        final long epoch = controller.checkpointEpoch.get();
        try {
            final CubismHistory cubismHistory = historyProvider();
            final HistorySnapshot current = captureHistorySnapshotSafely();
            final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, false);
            if (state.status() == TurnCheckpointState.Status.INVALIDATED) {
                finishCheckpointNavigation(
                        epoch, cubismHistory, invalidationFeedbackKey(state.invalidationReason()), true);
                return;
            }
            if (state.status() == TurnCheckpointState.Status.SUBSEQUENT_EDITS) {
                publishTurnCheckpointStates(cubismHistory, current);
                if (!controller.ui(() -> {
                    final AtomicBoolean settled = new AtomicBoolean();
                    try {
                        controller.view.confirmCheckpointRollbackAsync(state, confirmed -> {
                            if (!settled.compareAndSet(false, true)) return;
                            continueCheckpointRollbackAfterConfirmation(
                                    checkpointId, checkpoint, epoch, Boolean.TRUE.equals(confirmed));
                        });
                    } catch (RuntimeException failure) {
                        if (settled.compareAndSet(false, true)) {
                            controller
                                    .context
                                    .logger()
                                    .warn("ACP turn checkpoint confirmation failed safely: " + failure.getMessage());
                            finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
                        }
                    }
                })) {
                    releaseNavigation(epoch);
                }
                return;
            }
            startCheckpointMove(epoch, cubismHistory, checkpoint, current, state);
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP turn checkpoint navigation failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
        }
    }

    private void continueCheckpointRollbackAfterConfirmation(
            final String checkpointId, final TurnCheckpoint checkpoint, final long epoch, final boolean confirmed) {
        if (!controller.submit(() -> {
            if (controller.closed.get() || controller.checkpointEpoch.get() != epoch) {
                return;
            }
            final CubismHistory cubismHistory = historyProvider();
            if (!confirmed || controller.prompting || !isActiveCheckpoint(checkpointId, checkpoint)) {
                releaseNavigation(epoch);
                publishTurnCheckpointStates(cubismHistory, captureHistorySnapshotSafely());
                return;
            }
            try {
                final HistorySnapshot current = captureHistorySnapshotSafely();
                final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, false);
                if (state.status() == TurnCheckpointState.Status.INVALIDATED) {
                    finishCheckpointNavigation(
                            epoch, cubismHistory, invalidationFeedbackKey(state.invalidationReason()), true);
                    return;
                }
                startCheckpointMove(epoch, cubismHistory, checkpoint, current, state);
            } catch (RuntimeException failure) {
                controller
                        .context
                        .logger()
                        .warn("ACP turn checkpoint navigation failed safely: " + failure.getMessage());
                finishCheckpointNavigation(epoch, historyProvider(), "checkpoint.error.unavailable", true);
            }
        })) {
            releaseNavigation(epoch);
        }
    }

    private void startCheckpointMove(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot current,
            final TurnCheckpointState state) {
        final boolean rollingBack = state.status() != TurnCheckpointState.Status.ROLLED_BACK;
        final int targetPosition = rollingBack ? checkpoint.startPosition() : checkpoint.endPosition();
        publishTurnCheckpointStates(cubismHistory, current);
        scheduleMoveBatch(
                epoch, cubismHistory, checkpoint, current, targetPosition, INITIAL_MOVE_BATCH_SIZE, rollingBack);
    }

    private void scheduleMoveBatch(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot expected,
            final int targetPosition,
            final int batchSize,
            final boolean rollingBack) {
        try {
            controller
                    .context
                    .uiScheduler()
                    .runOnUiThread(() -> runMoveBatchOnUiThread(
                            epoch, cubismHistory, checkpoint, expected, targetPosition, batchSize, rollingBack));
        } catch (RuntimeException failure) {
            controller
                    .context
                    .logger()
                    .warn("ACP turn checkpoint UI scheduling failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.unavailable", true);
        }
    }

    private void runMoveBatchOnUiThread(
            final long epoch,
            final CubismHistory cubismHistory,
            final TurnCheckpoint checkpoint,
            final HistorySnapshot expected,
            final int targetPosition,
            final int batchSize,
            final boolean rollingBack) {
        if (controller.closed.get() || controller.checkpointEpoch.get() != epoch) {
            return;
        }
        if (controller.prompting) {
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.busy", true);
            return;
        }
        try {
            final HistorySnapshot current =
                    cubismHistory == null ? HistorySnapshot.unavailable() : cubismHistory.snapshot();
            if (!checkpoint.matchesBatchExpectation(cubismHistory, expected, current)) {
                finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.stale", true);
                return;
            }
            if (current.position() == targetPosition) {
                finishCheckpointNavigation(
                        epoch,
                        cubismHistory,
                        rollingBack ? "checkpoint.status.rolled-back" : "checkpoint.status.redone",
                        false);
                return;
            }
            final int remaining = targetPosition - current.position();
            final int count = Math.min(batchSize, Math.abs(remaining));
            final int next = current.position() + Integer.signum(remaining) * count;
            final long started = System.nanoTime();
            final HistoryMoveResult result = cubismHistory.moveTo(current, next);
            if (result.outcome() != HistoryMoveResult.Outcome.MOVED
                    || result.snapshot().position() != next) {
                controller
                        .context
                        .logger()
                        .warn("ACP turn checkpoint navigation stopped: "
                                + result.outcome()
                                + " ("
                                + result.diagnosticId().orElse("unknown")
                                + ")");
                finishCheckpointNavigation(epoch, cubismHistory, moveOutcomeFeedbackKey(result.outcome()), true);
                return;
            }
            final HistorySnapshot moved = result.snapshot();
            if (moved.position() == targetPosition) {
                finishCheckpointNavigation(
                        epoch,
                        cubismHistory,
                        rollingBack ? "checkpoint.status.rolled-back" : "checkpoint.status.redone",
                        false);
                return;
            }
            final long elapsed = Math.max(1L, System.nanoTime() - started);
            final int nextBatchSize =
                    (int) Math.max(1L, Math.min(MAX_MOVE_BATCH_SIZE, MOVE_BATCH_BUDGET_NANOS * count / elapsed));
            scheduleMoveBatch(epoch, cubismHistory, checkpoint, moved, targetPosition, nextBatchSize, rollingBack);
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP turn checkpoint move failed safely: " + failure.getMessage());
            finishCheckpointNavigation(epoch, cubismHistory, "checkpoint.error.unavailable", true);
        }
    }

    private void finishCheckpointNavigation(
            final long epoch, final CubismHistory cubismHistory, final String feedbackKey, final boolean error) {
        releaseNavigation(epoch);
        if (controller.closed.get() || controller.checkpointEpoch.get() != epoch) return;
        controller.submit(() -> {
            if (controller.checkpointEpoch.get() != epoch) return;
            final HistorySnapshot latest = captureHistorySnapshotSafely();
            publishTurnCheckpointStates(cubismHistory, latest);
            if (feedbackKey != null && !feedbackKey.isBlank()) {
                controller.ui(() -> controller.view.showCheckpointFeedback(feedbackKey, error));
            }
        });
    }

    private void releaseNavigation(final long epoch) {
        if (controller.checkpointEpoch.get() == epoch) {
            controller.navigatingHistory.set(false);
        }
    }

    private boolean isActiveCheckpoint(final String checkpointId, final TurnCheckpoint expected) {
        synchronized (controller.stateLock) {
            return Objects.equals(controller.activeCheckpoints.get(checkpointId), expected);
        }
    }

    List<TurnCheckpointState> registerActiveCheckpointLocked(final TurnCheckpoint checkpoint) {
        controller.activeCheckpoints.put(checkpoint.id(), checkpoint);
        if (controller.activeCheckpoints.size() <= AcpChatController.MAX_ACTIVE_CHECKPOINTS) {
            return List.of();
        }
        final List<TurnCheckpointState> evicted = new ArrayList<>();
        final var iterator = controller.activeCheckpoints.values().iterator();
        while (controller.activeCheckpoints.size() > AcpChatController.MAX_ACTIVE_CHECKPOINTS && iterator.hasNext()) {
            final TurnCheckpoint oldest = iterator.next();
            iterator.remove();
            evicted.add(oldest.invalidated(TurnCheckpointState.InvalidationReason.HISTORY_CHANGED, false));
        }
        return List.copyOf(evicted);
    }

    void publishTurnCheckpointStates(final CubismHistory cubismHistory, final HistorySnapshot current) {
        final List<TurnCheckpoint> snapshotList;
        synchronized (controller.stateLock) {
            if (controller.activeCheckpoints.isEmpty()) return;
            snapshotList = List.copyOf(controller.activeCheckpoints.values());
        }
        final boolean busy = controller.prompting || controller.navigatingHistory.get();
        final List<TurnCheckpointState> states = new ArrayList<>(snapshotList.size());
        final List<String> permanentlyInvalidated = new ArrayList<>();
        for (TurnCheckpoint checkpoint : snapshotList) {
            final TurnCheckpointState state = checkpoint.evaluate(cubismHistory, current, busy);
            states.add(state);
            if (isTerminalInvalidation(state)) {
                permanentlyInvalidated.add(checkpoint.id());
            }
        }
        if (!permanentlyInvalidated.isEmpty()) {
            synchronized (controller.stateLock) {
                for (String id : permanentlyInvalidated) {
                    controller.activeCheckpoints.remove(id);
                }
            }
        }
        controller.ui(() -> controller.view.updateTurnCheckpoints(List.copyOf(states)));
    }

    private static boolean isTerminalInvalidation(final TurnCheckpointState state) {
        return state.status() == TurnCheckpointState.Status.INVALIDATED
                && (state.invalidationReason() == TurnCheckpointState.InvalidationReason.HISTORY_CHANGED
                        || state.invalidationReason() == TurnCheckpointState.InvalidationReason.DIVERGED);
    }

    void clearActiveCheckpoints() {
        controller.checkpointEpoch.incrementAndGet();
        controller.navigatingHistory.set(false);
        synchronized (controller.stateLock) {
            controller.activeCheckpoints.clear();
        }
    }

    CubismHistory historyProvider() {
        try {
            final var cubism = controller.context.cubism();
            return cubism == null ? null : cubism.history();
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP could not access Cubism history safely");
            return null;
        }
    }

    HistorySnapshot captureHistorySnapshotSafely() {
        final CubismHistory cubismHistory = historyProvider();
        if (cubismHistory == null) {
            return HistorySnapshot.unavailable();
        }
        try {
            final HistorySnapshot snapshot = cubismHistory.snapshot();
            return snapshot == null ? HistorySnapshot.unavailable() : snapshot;
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP could not read Cubism history snapshot safely");
            return HistorySnapshot.unavailable();
        }
    }

    private static String invalidationFeedbackKey(final TurnCheckpointState.InvalidationReason reason) {
        return switch (reason) {
            case DOCUMENT_CHANGED -> "checkpoint.error.document-changed";
            case UNAVAILABLE -> "checkpoint.error.unavailable";
            case HISTORY_CHANGED, DIVERGED, CURSOR_BEFORE_TURN, NONE -> "checkpoint.error.stale";
        };
    }

    private static String moveOutcomeFeedbackKey(final HistoryMoveResult.Outcome outcome) {
        return switch (outcome) {
            case REJECTED_STALE -> "checkpoint.error.stale";
            case PARTIAL_MOVE -> "checkpoint.error.partial-move";
            case UNAVAILABLE -> "checkpoint.error.unavailable";
            case INVALID_POSITION, FAILED_UNKNOWN_POSITION, NO_CHANGE, MOVED -> "checkpoint.error.move-failed";
        };
    }
}
