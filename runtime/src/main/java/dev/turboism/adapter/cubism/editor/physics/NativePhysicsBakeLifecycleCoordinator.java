package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.bake.PhysicsBakeSupport;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Package-private lifecycle and deferred-semantic scope coordinator for synchronous and
 * asynchronous physics bake execution in {@link NativePhysicsBakeBridge}.
 */
final class NativePhysicsBakeLifecycleCoordinator {

    private NativePhysicsBakeLifecycleCoordinator() {}

    static PhysicsSettings.PhysicsBakeResult runSync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final PhysicsBakeLifecycleEvents events,
            final Optional<String> targetScene) {
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> executeAdmittedSyncBake(
                        resolver,
                        modelGuard,
                        authoringCoordinator,
                        identity,
                        modelSource,
                        model,
                        request,
                        events,
                        targetScene),
                ignored -> true);
    }

    static CompletableFuture<PhysicsSettings.PhysicsBakeResult> runAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor,
            final PhysicsBakeLifecycleEvents events,
            final Optional<String> targetScene) {
        return DeferredSemanticLifecycleScope.enterAsyncConfirmedIfPresent(() -> executeAdmittedAsyncBake(
                        resolver,
                        modelGuard,
                        authoringCoordinator,
                        identity,
                        modelSource,
                        model,
                        request,
                        workerExecutor,
                        events,
                        targetScene))
                .toCompletableFuture();
    }

    private static PhysicsSettings.PhysicsBakeResult executeAdmittedSyncBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final PhysicsBakeLifecycleEvents events,
            final Optional<String> targetScene) {
        events.before(PhysicsBakeLifecycleEvent.Mode.SYNC, identity, targetScene);
        boolean finalized = false;
        int bakedParameterCount = 0;
        int totalKeyframesWritten = 0;
        NativePhysicsBakeBridge.BakeSnapshot snapshot = null;
        try {
            snapshot = EditorHostThread.dispatch(
                    NativePhysicsBakeBridge.BAKE_LABEL,
                    () -> NativePhysicsBakeBridge.captureBakeSnapshotOnEdt(
                            resolver, modelGuard, authoringCoordinator, identity, modelSource, model, request));
            final Map<ParameterId, PhysicsBakeSupport.BakedTrackSamples> simulated =
                    NativePhysicsBakeBridge.simulateOffEdt(resolver, snapshot);
            final NativePhysicsBakeBridge.BakeSnapshot capturedSnapshot = snapshot;
            final PhysicsSettings.PhysicsBakeResult result = EditorHostThread.dispatch(
                    NativePhysicsBakeBridge.BAKE_LABEL,
                    () -> NativePhysicsBakeBridge.commitAndCleanupOnEdt(
                            resolver,
                            modelGuard,
                            authoringCoordinator,
                            identity,
                            model,
                            capturedSnapshot,
                            simulated,
                            request));
            finalized = true;
            bakedParameterCount = result.keyframeCountsByParameter().size();
            totalKeyframesWritten = result.totalKeyframesWritten();
            events.on(
                    PhysicsBakeLifecycleEvent.Mode.SYNC,
                    identity,
                    targetScene,
                    bakedParameterCount,
                    totalKeyframesWritten);
            return result;
        } finally {
            try {
                if (!finalized && snapshot != null) {
                    NativePhysicsBakeBridge.cleanupAfterFailure(resolver, snapshot);
                }
            } finally {
                events.after(
                        PhysicsBakeLifecycleEvent.Mode.SYNC,
                        identity,
                        targetScene,
                        finalized,
                        bakedParameterCount,
                        totalKeyframesWritten);
            }
        }
    }

    private static CompletableFuture<PhysicsSettings.PhysicsBakeResult> executeAdmittedAsyncBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor,
            final PhysicsBakeLifecycleEvents events,
            final Optional<String> targetScene) {
        events.before(PhysicsBakeLifecycleEvent.Mode.ASYNC, identity, targetScene);
        final AtomicBoolean afterPublished = new AtomicBoolean(false);
        final NativePhysicsBakeBridge.BakeSnapshot snapshot;
        boolean stage1Completed = false;
        try {
            snapshot = EditorHostThread.dispatch(
                    NativePhysicsBakeBridge.BAKE_LABEL,
                    () -> NativePhysicsBakeBridge.captureBakeSnapshotOnEdt(
                            resolver, modelGuard, authoringCoordinator, identity, modelSource, model, request));
            stage1Completed = true;
        } finally {
            if (!stage1Completed) {
                publishAsyncAfterOnce(events, afterPublished, identity, targetScene, false, 0, 0);
            }
        }
        final CompletableFuture<Map<ParameterId, PhysicsBakeSupport.BakedTrackSamples>> simFuture;
        boolean stage2Submitted = false;
        try {
            simFuture = CompletableFuture.supplyAsync(
                    () -> NativePhysicsBakeBridge.simulateOffEdt(resolver, snapshot), workerExecutor);
            stage2Submitted = true;
        } finally {
            if (!stage2Submitted) {
                try {
                    NativePhysicsBakeBridge.cleanupAfterFailure(resolver, snapshot);
                } finally {
                    publishAsyncAfterOnce(events, afterPublished, identity, targetScene, false, 0, 0);
                }
            }
        }
        final CompletableFuture<PhysicsSettings.PhysicsBakeResult> resultFuture = new CompletableFuture<>();
        simFuture.whenComplete((simulated, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof CompletionException ce && ce.getCause() != null ? ce.getCause() : failure;
                EdtDispatch.postDeferred("native-physics-bake-lifecycle-coordinator", () -> {
                    try {
                        NativePhysicsBakeBridge.restoreModelParamsOnce(resolver, snapshot);
                        NativePhysicsBakeBridge.restorePlayheadsAndExitSession(resolver, snapshot);
                    } catch (final Throwable cleanupFailure) {
                        FatalErrors.rethrowIfFatal(cleanupFailure);
                        cause.addSuppressed(cleanupFailure);
                    } finally {
                        try {
                            NativePhysicsBakeBridge.exitBakeSessionOnce(snapshot);
                        } finally {
                            publishAsyncAfterOnce(events, afterPublished, identity, targetScene, false, 0, 0);
                        }
                    }
                    resultFuture.completeExceptionally(cause);
                });
                return;
            }
            EdtDispatch.postDeferred("native-physics-bake-lifecycle-coordinator", () -> {
                boolean committed = false;
                int bakedParameterCount = 0;
                int totalKeyframesWritten = 0;
                try {
                    if (resultFuture.isCancelled()) {
                        NativePhysicsBakeBridge.restoreModelParamsOnce(resolver, snapshot);
                        NativePhysicsBakeBridge.restorePlayheadsAndExitSession(resolver, snapshot);
                        return;
                    }
                    final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.commitAndCleanupOnEdt(
                            resolver, modelGuard, authoringCoordinator, identity, model, snapshot, simulated, request);
                    committed = true;
                    bakedParameterCount = result.keyframeCountsByParameter().size();
                    totalKeyframesWritten = result.totalKeyframesWritten();
                    events.on(
                            PhysicsBakeLifecycleEvent.Mode.ASYNC,
                            identity,
                            targetScene,
                            bakedParameterCount,
                            totalKeyframesWritten);
                    resultFuture.complete(result);
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    resultFuture.completeExceptionally(commitFailure);
                } finally {
                    try {
                        NativePhysicsBakeBridge.exitBakeSessionOnce(snapshot);
                    } finally {
                        publishAsyncAfterOnce(
                                events,
                                afterPublished,
                                identity,
                                targetScene,
                                committed,
                                bakedParameterCount,
                                totalKeyframesWritten);
                    }
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                simFuture.cancel(false);
            }
        });
        return resultFuture;
    }

    private static void publishAsyncAfterOnce(
            final PhysicsBakeLifecycleEvents events,
            final AtomicBoolean afterPublished,
            final String identity,
            final Optional<String> targetScene,
            final boolean committed,
            final int bakedParameterCount,
            final int totalKeyframesWritten) {
        if (afterPublished.compareAndSet(false, true)) {
            events.after(
                    PhysicsBakeLifecycleEvent.Mode.ASYNC,
                    identity,
                    targetScene,
                    committed,
                    bakedParameterCount,
                    totalKeyframesWritten);
        }
    }
}
