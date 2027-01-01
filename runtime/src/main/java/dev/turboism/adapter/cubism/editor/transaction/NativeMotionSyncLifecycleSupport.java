package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Four-phase {@link AnimationBakeLifecycleEvent} helper for
 * {@code NativeMotionSyncBridge}, keeping bridge files concise and within line-count ratchets.
 */
public final class NativeMotionSyncLifecycleSupport {

    private static final ThreadLocal<BakeContext> SCOPED_CONTEXT = new ThreadLocal<>();

    private record BakeContext(AnimationBakeLifecycleEvents events, Optional<String> sceneGuid) {}

    private NativeMotionSyncLifecycleSupport() {}

    /**
     * Runs {@code action} with {@code events} bound as the active animation-bake lifecycle publisher
     * on the current thread.
     *
     * @param <T> result type returned by {@code action}
     * @param events session animation-bake lifecycle publisher (falls back to {@link AnimationBakeLifecycleEvents#NO_OP} when {@code null})
     * @param action action to execute while {@code events} is bound
     * @return result returned by {@code action}
     */
    public static <T> T withBakeEvents(final AnimationBakeLifecycleEvents events, final Supplier<T> action) {
        return withBakeContext(events, Optional.empty(), action);
    }

    /**
     * Runs {@code action} with {@code events} and {@code sceneGuid} bound as the active animation-bake
     * lifecycle context on the current thread.
     *
     * @param <T> result type returned by {@code action}
     * @param events session animation-bake lifecycle publisher (falls back to {@link AnimationBakeLifecycleEvents#NO_OP} when {@code null})
     * @param sceneGuid optional scene GUID associated with the bake
     * @param action action to execute while the context is bound
     * @return result returned by {@code action}
     */
    public static <T> T withBakeContext(
            final AnimationBakeLifecycleEvents events, final Optional<String> sceneGuid, final Supplier<T> action) {
        final BakeContext previous = SCOPED_CONTEXT.get();
        SCOPED_CONTEXT.set(new BakeContext(resolve(events), sceneGuid == null ? Optional.empty() : sceneGuid));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                SCOPED_CONTEXT.remove();
            } else {
                SCOPED_CONTEXT.set(previous);
            }
        }
    }

    /**
     * Returns the currently scoped {@link AnimationBakeLifecycleEvents} publisher on this thread,
     * or {@link AnimationBakeLifecycleEvents#NO_OP} when none is bound.
     *
     * @return active animation-bake lifecycle publisher
     */
    public static AnimationBakeLifecycleEvents currentEvents() {
        final BakeContext context = SCOPED_CONTEXT.get();
        return context == null ? AnimationBakeLifecycleEvents.NO_OP : context.events();
    }

    /**
     * Returns the currently scoped scene GUID on this thread, or {@link Optional#empty()} when none is bound.
     *
     * @return optional scoped scene GUID
     */
    public static Optional<String> currentSceneGuid() {
        final BakeContext context = SCOPED_CONTEXT.get();
        return context == null ? Optional.empty() : context.sceneGuid();
    }

    /**
     * Executes a synchronous MotionSync settings replacement guarded by four-phase
     * {@link AnimationBakeLifecycleEvent} publication.
     *
     * @param events animation-bake lifecycle publisher (defaults to no-op when {@code null})
     * @param identity logical model identity string
     * @param action replacement mutation returning the updated {@link MotionSyncSettings}
     * @return updated {@link MotionSyncSettings} snapshot
     */
    public static MotionSyncSettings executeReplace(
            final AnimationBakeLifecycleEvents events,
            final String identity,
            final Supplier<MotionSyncSettings> action) {
        final AnimationBakeLifecycleEvents resolved = resolve(events);
        return resolved.execute(
                AnimationBakeLifecycleEvent.Kind.MOTION_SYNC_SETTINGS_REPLACE,
                AnimationBakeLifecycleEvent.Mode.SYNC,
                identity,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                action,
                result -> new AnimationBakeLifecycleEvents.BakeMetrics(
                        result.settings().size(), 0, 0));
    }

    /**
     * Executes a synchronous MotionSync bake guarded by four-phase
     * {@link AnimationBakeLifecycleEvent} publication.
     *
     * @param events animation-bake lifecycle publisher (defaults to no-op when {@code null})
     * @param identity logical model identity string
     * @param request MotionSync bake request parameters
     * @param action synchronous bake action returning the {@link MotionSyncSettings.BakeResult}
     * @return completed {@link MotionSyncSettings.BakeResult}
     */
    public static MotionSyncSettings.BakeResult executeSyncBake(
            final AnimationBakeLifecycleEvents events,
            final String identity,
            final MotionSyncSettings.BakeRequest request,
            final Supplier<MotionSyncSettings.BakeResult> action) {
        final AnimationBakeLifecycleEvents resolved = resolve(events);
        final Optional<String> targetScene = request.target().map(MotionSyncSettings.BakeTarget::sceneGuid);
        final Optional<String> targetTrack = request.target().map(MotionSyncSettings.BakeTarget::trackGuid);
        final Optional<String> audioSource = Optional.of(request.audioFile().toString());
        return resolved.execute(
                AnimationBakeLifecycleEvent.Kind.MOTION_SYNC_MODEL,
                AnimationBakeLifecycleEvent.Mode.SYNC,
                identity,
                targetScene,
                targetTrack,
                audioSource,
                action,
                result -> new AnimationBakeLifecycleEvents.BakeMetrics(
                        result.parameterKeyframes().size(), result.keyframesWritten(), 0));
    }

    /**
     * Runs the three-stage asynchronous MotionSync bake pipeline (EDT snapshot, off-EDT analysis,
     * optional EDT timeline commit) with synchronous {@code BeforeVeto}/{@code Before} guarding and
     * terminal {@code On}/{@code After} publication.
     *
     * @param <S> stage-1 EDT snapshot type
     * @param <C> stage-2 off-EDT computation type
     * @param events animation-bake lifecycle publisher (defaults to no-op when {@code null})
     * @param kind bake lifecycle kind
     * @param targetId logical bake target identifier
     * @param sceneGuid optional target scene GUID
     * @param trackGuid optional target track GUID
     * @param audioSource optional audio source identifier
     * @param bakeLabel human-readable EDT dispatch label
     * @param workerExecutor executor lane for stage-2 audio analysis
     * @param stage1OnEdt stage-1 EDT snapshot supplier
     * @param stage2OffEdt stage-2 off-EDT computation taking snapshot and cancellation flag
     * @param commitToTimeline whether stage-3 EDT commit should run
     * @param stage3CommitOnEdt stage-3 EDT commit function returning written keyframe count
     * @param noCommitResult result builder used when {@code commitToTimeline} is {@code false}
     * @param committedResult result builder used when {@code commitToTimeline} is {@code true}
     * @return future completing with the {@link MotionSyncSettings.BakeResult}
     */
    public static <S, C> CompletableFuture<MotionSyncSettings.BakeResult> runAsyncPipeline(
            final AnimationBakeLifecycleEvents events,
            final AnimationBakeLifecycleEvent.Kind kind,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSource,
            final String bakeLabel,
            final Executor workerExecutor,
            final Supplier<S> stage1OnEdt,
            final BiFunction<S, AtomicBoolean, C> stage2OffEdt,
            final boolean commitToTimeline,
            final Function<C, Integer> stage3CommitOnEdt,
            final BiFunction<S, C, MotionSyncSettings.BakeResult> noCommitResult,
            final TriFunction<S, C, Integer, MotionSyncSettings.BakeResult> committedResult) {
        final AsyncBakeGuard guard = startAsyncBake(events, kind, targetId, sceneGuid, trackGuid, audioSource);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final S snapshot;
        try {
            snapshot = EditorHostThread.dispatch(bakeLabel, stage1OnEdt::get);
        } catch (final Throwable stage1Failure) {
            FatalErrors.rethrowIfFatal(stage1Failure);
            guard.completeFailure();
            throw stage1Failure;
        }
        final CompletableFuture<C> analysisFuture =
                CompletableFuture.supplyAsync(() -> stage2OffEdt.apply(snapshot, cancelled), workerExecutor);
        final CompletableFuture<MotionSyncSettings.BakeResult> resultFuture = new CompletableFuture<>();
        analysisFuture.whenComplete((computed, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof CompletionException ce && ce.getCause() != null ? ce.getCause() : failure;
                guard.completeFailure();
                resultFuture.completeExceptionally(cause);
                return;
            }
            if (resultFuture.isCancelled() || cancelled.get()) {
                guard.completeFailure();
                return;
            }
            if (!commitToTimeline) {
                final MotionSyncSettings.BakeResult result = noCommitResult.apply(snapshot, computed);
                guard.completeSuccess(result);
                resultFuture.complete(result);
                return;
            }
            EdtDispatch.postDeferred("native-motion-sync-bridge", () -> {
                if (resultFuture.isCancelled() || cancelled.get()) {
                    guard.completeFailure();
                    return;
                }
                try {
                    final int keyframesWritten = stage3CommitOnEdt.apply(computed);
                    final MotionSyncSettings.BakeResult result =
                            committedResult.apply(snapshot, computed, keyframesWritten);
                    guard.completeSuccess(result);
                    resultFuture.complete(result);
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    guard.completeFailure();
                    resultFuture.completeExceptionally(commitFailure);
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                cancelled.set(true);
                analysisFuture.cancel(true);
                guard.completeFailure();
            }
        });
        return resultFuture;
    }

    /**
     * Functional interface representing a three-argument function.
     *
     * @param <A> first argument type
     * @param <B> second argument type
     * @param <C> third argument type
     * @param <R> return type
     */
    @FunctionalInterface
    public interface TriFunction<A, B, C, R> {
        /**
         * Applies this function to the given arguments.
         *
         * @param a first argument
         * @param b second argument
         * @param c third argument
         * @return function result
         */
        R apply(A a, B b, C c);
    }

    /**
     * Performs synchronous {@code BeforeVeto} and {@code Before} publication for an asynchronous
     * MotionSync bake and returns a one-shot {@link AsyncBakeGuard} for terminal phase reporting.
     *
     * @param events animation-bake lifecycle publisher (defaults to no-op when {@code null})
     * @param kind bake lifecycle kind
     * @param targetId logical bake target identifier
     * @param sceneGuid optional target scene GUID
     * @param trackGuid optional target track GUID
     * @param audioSource optional audio source identifier
     * @return guard responsible for emitting {@code On}/{@code After} once
     */
    public static AsyncBakeGuard startAsyncBake(
            final AnimationBakeLifecycleEvents events,
            final AnimationBakeLifecycleEvent.Kind kind,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSource) {
        final AnimationBakeLifecycleEvents resolved = resolve(events);
        final Optional<String> resolvedScene = sceneGuid == null ? Optional.empty() : sceneGuid;
        final Optional<String> resolvedTrack = trackGuid == null ? Optional.empty() : trackGuid;
        final Optional<String> vetoReason = resolved.checkBeforeVetoAndPublishBefore(
                kind, AnimationBakeLifecycleEvent.Mode.ASYNC, targetId, resolvedScene, resolvedTrack, audioSource);
        if (vetoReason.isPresent()) {
            throw new AnimationBakeVetoedException(kind, vetoReason.get());
        }
        return new AsyncBakeGuard(resolved, kind, targetId, resolvedScene, resolvedTrack, audioSource);
    }

    private static AnimationBakeLifecycleEvents resolve(final AnimationBakeLifecycleEvents events) {
        return events == null ? AnimationBakeLifecycleEvents.NO_OP : events;
    }

    /**
     * One-shot terminal lifecycle guard ensuring each asynchronous bake emits {@code On} and
     * {@code After} at most once across completion, failure, and cancellation paths.
     */
    public static final class AsyncBakeGuard {
        private final AnimationBakeLifecycleEvents events;
        private final AnimationBakeLifecycleEvent.Kind kind;
        private final String targetId;
        private final Optional<String> sceneGuid;
        private final Optional<String> trackGuid;
        private final Optional<String> audioSource;
        private final AtomicBoolean completed = new AtomicBoolean(false);

        private AsyncBakeGuard(
                final AnimationBakeLifecycleEvents events,
                final AnimationBakeLifecycleEvent.Kind kind,
                final String targetId,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> audioSource) {
            this.events = events;
            this.kind = kind;
            this.targetId = targetId;
            this.sceneGuid = sceneGuid;
            this.trackGuid = trackGuid;
            this.audioSource = audioSource;
        }

        /**
         * Publishes {@code On} and {@code After(succeeded=true)} with metrics extracted from {@code result}
         * if this guard has not already completed.
         *
         * @param result completed MotionSync bake result
         */
        public void completeSuccess(final MotionSyncSettings.BakeResult result) {
            if (completed.compareAndSet(false, true)) {
                final AnimationBakeLifecycleEvents.BakeMetrics metrics = new AnimationBakeLifecycleEvents.BakeMetrics(
                        result.parameterKeyframes().size(), result.keyframesWritten(), 0);
                events.publishOn(
                        kind,
                        AnimationBakeLifecycleEvent.Mode.ASYNC,
                        targetId,
                        sceneGuid,
                        trackGuid,
                        audioSource,
                        metrics);
                events.publishAfter(
                        kind,
                        AnimationBakeLifecycleEvent.Mode.ASYNC,
                        targetId,
                        sceneGuid,
                        trackGuid,
                        audioSource,
                        metrics,
                        true);
            }
        }

        /**
         * Publishes {@code After(succeeded=false)} with zero metrics if this guard has not already completed.
         */
        public void completeFailure() {
            if (completed.compareAndSet(false, true)) {
                events.publishAfter(
                        kind,
                        AnimationBakeLifecycleEvent.Mode.ASYNC,
                        targetId,
                        sceneGuid,
                        trackGuid,
                        audioSource,
                        AnimationBakeLifecycleEvents.BakeMetrics.ZERO,
                        false);
            }
        }
    }
}
