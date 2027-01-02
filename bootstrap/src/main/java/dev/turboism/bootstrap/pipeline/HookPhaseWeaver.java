package dev.turboism.bootstrap.pipeline;

import dev.turboism.bootstrap.pipeline.BootstrapThreadFactory.PhaseExecutor;
import dev.turboism.bootstrap.pipeline.BootstrapThreadFactory.WaitStatus;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.DeferredWeave;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.HookInstallCostProbe.PhaseTotals;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.WeaveRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Handles deferred weave preparation, batched retransformation, verification, and rollback for one
 * phase of {@link HookInstallPipeline}.
 */
final class HookPhaseWeaver {

    private final HookInstallPipeline pipeline;

    HookPhaseWeaver(final HookInstallPipeline pipeline) {
        this.pipeline = pipeline;
    }

    /**
     * Weaves deferred hooks of one phase in declaration order, combining their retransformations
     * into one JVM safepoint when multiple hooks share the same instrumentation.
     */
    List<HookContributor> weavePhaseHooks(
            final List<HookContributor> ordered,
            final Map<HookContributor, HookInstallPipeline.BoundHook> bound,
            final HookEnvironment environment,
            final PhaseTotals phaseCost,
            final PhaseExecutor phaseExecutor) {
        final List<HookInstallPipeline.BoundHook> deferredOrder = new ArrayList<>();
        for (HookContributor contributor : ordered) {
            final HookInstallPipeline.BoundHook pending = bound.get(contributor);
            if (pending != null && !pending.deferred().isEmpty()) {
                deferredOrder.add(pending);
            }
        }
        final Optional<WeaveRetransform.Gateway> batchGateway = deferredOrder.size() <= 1
                ? Optional.empty()
                : pipeline.retransform.gatewayFor(deferredWeaves(deferredOrder));
        if (batchGateway.isEmpty()) {
            final List<HookContributor> installed = new ArrayList<>();
            final long inlineWeaveStartedAt = System.nanoTime();
            HookInstallCostProbe.begin();
            try {
                for (HookContributor contributor : ordered) {
                    final HookInstallPipeline.BoundHook pending = bound.get(contributor);
                    if (pending != null && weaveBoundHook(pending, environment)) {
                        installed.add(contributor);
                    }
                }
            } finally {
                phaseCost.recordProbeTotals();
                if (!deferredOrder.isEmpty()) {
                    phaseCost.retransformNanos.addAndGet(System.nanoTime() - inlineWeaveStartedAt);
                }
            }
            return installed;
        }
        final List<HookInstallPipeline.BoundHook> parallelPrepare = new ArrayList<>();
        for (HookInstallPipeline.BoundHook pending : deferredOrder) {
            if (isParallelPrepareEligible(pending)) {
                parallelPrepare.add(pending);
            }
        }
        final Map<HookInstallPipeline.BoundHook, Throwable> prepareFailures = new IdentityHashMap<>();
        final List<HookInstallPipeline.BoundHook> preparedHooks = new ArrayList<>(deferredOrder.size());
        final Set<Class<?>> batchTargets = new LinkedHashSet<>();
        final long prepareWallStartedAt = System.nanoTime();
        try {
            final Set<HookInstallPipeline.BoundHook> preparedConcurrently =
                    Collections.newSetFromMap(new IdentityHashMap<>());
            if (parallelPrepare.size() > 1) {
                final PrepareOutcome outcome =
                        prepareConcurrently(parallelPrepare, prepareFailures, phaseCost, phaseExecutor);
                if (outcome != PrepareOutcome.COMPLETED) {
                    for (final HookInstallPipeline.BoundHook pending : deferredOrder) {
                        HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment);
                        if (outcome == PrepareOutcome.ABORTED_QUIESCED) {
                            pipeline.registry
                                    .get()
                                    .closeHook(pending.contributor().id(), pipeline.warn, pipeline.info);
                        }
                    }
                    final List<HookContributor> installed = new ArrayList<>();
                    for (final HookContributor contributor : ordered) {
                        final HookInstallPipeline.BoundHook pending = bound.get(contributor);
                        if (pending != null && pending.deferred().isEmpty()) {
                            installed.add(contributor);
                        }
                    }
                    return installed;
                }
                preparedConcurrently.addAll(parallelPrepare);
            }
            HookInstallCostProbe.begin();
            try {
                // Complete read-only target preparation (and LoadedClassSnapshot sampling) for all
                // remaining hooks before any eager bridge construction can load host classes.
                for (final HookInstallPipeline.BoundHook pending : deferredOrder) {
                    if (preparedConcurrently.contains(pending)) {
                        continue;
                    }
                    try {
                        for (final DeferredWeave weave : pending.deferred()) {
                            weave.prepareReadOnly();
                        }
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        prepareFailures.put(pending, failure);
                    }
                }
                try (HookInstrumentation.BatchPrepareScope ignored = HookInstrumentation.beginBatchPrepare()) {
                    for (HookInstallPipeline.BoundHook pending : deferredOrder) {
                        if (prepareBoundHook(pending, environment, batchTargets, prepareFailures.get(pending))) {
                            preparedHooks.add(pending);
                        }
                    }
                }
            } finally {
                phaseCost.recordProbeTotals();
            }
        } finally {
            phaseCost.prepareWallNanos.addAndGet(System.nanoTime() - prepareWallStartedAt);
        }
        final WeaveRetransform.Gateway gateway = batchGateway.orElseThrow();
        boolean batchSucceeded = true;
        if (!batchTargets.isEmpty()) {
            phaseCost.batchRetransforms.incrementAndGet();
            final long retransformStartedAt = System.nanoTime();
            try {
                gateway.retransform(batchTargets);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                batchSucceeded = false;
                pipeline.warn.accept("Turboism batched retransform fell back to per-hook weaving: "
                        + failure.getClass().getSimpleName());
            } finally {
                phaseCost.retransformNanos.addAndGet(System.nanoTime() - retransformStartedAt);
            }
        }
        final Set<HookContributor> wovenDeferred = Collections.newSetFromMap(new IdentityHashMap<>());
        if (batchSucceeded) {
            for (HookInstallPipeline.BoundHook pending : preparedHooks) {
                if (finishBoundHook(pending, environment)) {
                    wovenDeferred.add(pending.contributor());
                }
            }
        } else {
            // Roll back every prepared registration and replay hooks individually so one broken
            // hook cannot suppress healthy siblings.
            for (int i = preparedHooks.size() - 1; i >= 0; i--) {
                final HookInstallPipeline.BoundHook pending = preparedHooks.get(i);
                for (DeferredWeave weave : pending.deferred()) {
                    try {
                        weave.resetAfterBatchRollback();
                    } catch (Throwable cleanup) {
                        FatalErrors.rethrowIfFatal(cleanup);
                    }
                }
            }
            final long replayStartedAt = System.nanoTime();
            HookInstallCostProbe.begin();
            try {
                for (HookInstallPipeline.BoundHook pending : preparedHooks) {
                    if (weaveBoundHook(pending, environment)) {
                        wovenDeferred.add(pending.contributor());
                    }
                }
            } finally {
                phaseCost.recordProbeTotals();
                phaseCost.retransformNanos.addAndGet(System.nanoTime() - replayStartedAt);
            }
        }
        final List<HookContributor> installed = new ArrayList<>();
        for (HookContributor contributor : ordered) {
            final HookInstallPipeline.BoundHook pending = bound.get(contributor);
            if (pending == null) {
                continue;
            }
            if (pending.deferred().isEmpty() || wovenDeferred.contains(contributor)) {
                installed.add(contributor);
            }
        }
        return installed;
    }

    private static List<DeferredWeave> deferredWeaves(final List<HookInstallPipeline.BoundHook> hooks) {
        final List<DeferredWeave> weaves = new ArrayList<>();
        for (HookInstallPipeline.BoundHook pending : hooks) {
            weaves.addAll(pending.deferred());
        }
        return weaves;
    }

    private static boolean isParallelPrepareEligible(final HookInstallPipeline.BoundHook pending) {
        if (!pending.contributor().defersWeave() || pending.deferred().isEmpty()) {
            return false;
        }
        for (final DeferredWeave weave : pending.deferred()) {
            if (!weave.supportsParallelPrepare()) {
                return false;
            }
        }
        return true;
    }

    private enum PrepareOutcome {
        COMPLETED,
        ABORTED_QUIESCED,
        ABORTED_UNQUIESCED
    }

    private PrepareOutcome prepareConcurrently(
            final List<HookInstallPipeline.BoundHook> hooks,
            final Map<HookInstallPipeline.BoundHook, Throwable> prepareFailures,
            final PhaseTotals phaseCost,
            final PhaseExecutor phaseExecutor) {
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
        final List<Future<?>> futures = new CopyOnWriteArrayList<>();
        final ExecutorService pool = phaseExecutor.executor();
        WaitStatus status = WaitStatus.COMPLETED;
        boolean terminated = false;
        try {
            for (final HookInstallPipeline.BoundHook pending : hooks) {
                if (fatalFailure.get() != null) {
                    break;
                }
                futures.add(pool.submit(() -> {
                    HookInstallCostProbe.begin();
                    try (ArtifactJarSession ignoredSession = ArtifactJarSession.join(parentScope)) {
                        for (final DeferredWeave weave : pending.deferred()) {
                            weave.prepareReadOnly();
                        }
                    } catch (Throwable failure) {
                        // @containment-exempt: records first fatal failure and cancels siblings before rethrowing via
                        // FatalErrors.rethrowIfFatal
                        if (FatalErrors.isFatal(failure)) {
                            fatalFailure.compareAndSet(null, failure);
                            BootstrapThreadFactory.cancelAll(futures);
                            pool.shutdownNow();
                        }
                        FatalErrors.rethrowIfFatal(failure);
                        synchronized (prepareFailures) {
                            prepareFailures.put(pending, failure);
                        }
                    } finally {
                        phaseCost.recordProbeTotals();
                    }
                }));
            }
            status = BootstrapThreadFactory.awaitFutures(
                    futures, pipeline.prepareTimeoutNanos, fatalFailure, null, null);
        } finally {
            if (status != WaitStatus.COMPLETED || fatalFailure.get() != null) {
                BootstrapThreadFactory.cancelAll(futures);
                terminated = phaseExecutor.shutdownNowAndAwaitQuiesce(pipeline.prepareQuiesceNanos);
            } else {
                terminated = phaseExecutor.shutdownAndAwaitQuiesce(pipeline.prepareQuiesceNanos);
            }
        }
        final Throwable fatal = fatalFailure.get();
        if (fatal != null) {
            throw FatalErrors.propagate(fatal);
        }
        if (status == WaitStatus.TIMED_OUT || status == WaitStatus.INTERRUPTED) {
            final String reason = status == WaitStatus.TIMED_OUT ? "timed out" : "interrupted";
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism parallel hook preparation " + reason + " (quiesced=" + terminated
                            + "); aborting deferred weave phase",
                    null);
            pipeline.warn.accept(
                    "Turboism parallel hook preparation " + reason + "; deferred weave phase aborted safely");
            return terminated ? PrepareOutcome.ABORTED_QUIESCED : PrepareOutcome.ABORTED_UNQUIESCED;
        }
        if (!terminated) {
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism parallel hook preparation workers did not quiesce; aborting deferred weave phase",
                    null);
            pipeline.warn.accept(
                    "Turboism parallel hook preparation did not quiesce; deferred weave phase aborted safely");
            return PrepareOutcome.ABORTED_UNQUIESCED;
        }
        return PrepareOutcome.COMPLETED;
    }

    private boolean prepareBoundHook(
            final HookInstallPipeline.BoundHook pending,
            final HookEnvironment environment,
            final Set<Class<?>> batchTargets,
            final Throwable prePrepareFailure) {
        try {
            if (prePrepareFailure != null) {
                if (prePrepareFailure instanceof Exception exception) {
                    throw exception;
                }
                if (prePrepareFailure instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException("Hook preparation failed", prePrepareFailure);
            }
            for (DeferredWeave weave : pending.deferred()) {
                weave.setLazyFailureCallback(
                        () -> HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment));
                batchTargets.addAll(weave.prepareAndRegister());
            }
            return true;
        } catch (NativeOptimizationPolicy.SeamRefusalException refusal) {
            handleSeamRefusal(pending, environment, refusal);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment);
            pipeline.registry.get().closeHook(pending.contributor().id(), pipeline.warn, pipeline.info);
            return false;
        }
    }

    private boolean finishBoundHook(final HookInstallPipeline.BoundHook pending, final HookEnvironment environment) {
        try {
            for (DeferredWeave weave : pending.deferred()) {
                weave.finishAfterRetransform();
            }
            for (Runnable callback : pending.afterWeave()) {
                callback.run();
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment);
            pipeline.registry.get().closeHook(pending.contributor().id(), pipeline.warn, pipeline.info);
            return false;
        }
    }

    /**
     * Runs the weaves a binding pass deferred, in hook order. A failed weave withdraws the hook the
     * same way an inline installation failure does.
     */
    private boolean weaveBoundHook(final HookInstallPipeline.BoundHook pending, final HookEnvironment environment) {
        if (pending.deferred().isEmpty()) {
            return true;
        }
        try {
            for (DeferredWeave weave : pending.deferred()) {
                weave.setLazyFailureCallback(
                        () -> HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment));
                weave.weave();
            }
            for (Runnable callback : pending.afterWeave()) {
                callback.run();
            }
            return true;
        } catch (NativeOptimizationPolicy.SeamRefusalException refusal) {
            handleSeamRefusal(pending, environment, refusal);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment);
            pipeline.registry.get().closeHook(pending.contributor().id(), pipeline.warn, pipeline.info);
            return false;
        }
    }

    private void handleSeamRefusal(
            final HookInstallPipeline.BoundHook pending,
            final HookEnvironment environment,
            final NativeOptimizationPolicy.SeamRefusalException refusal) {
        final String line = pending.contributor().id() + " deferred=INACTIVE reason=" + refusal.reason()
                + NativeOptimizationPolicy.MESA_ONLY_RISK;
        if (environment.runtime().isPresent()) {
            environment.runtime().get().warn("bootstrap", line);
        } else {
            RuntimeDiagnostics.warn("bootstrap", line);
        }
        HookInstallPipeline.disableHookCapabilities(pending.contributor(), environment);
        pipeline.registry.get().closeHook(pending.contributor().id(), pipeline.warn, pipeline.info);
        if (pending.contributor() instanceof NativeOptimizationHookContributor reported) {
            reported.markDeferredRefusal(refusal.reason());
        }
    }
}
