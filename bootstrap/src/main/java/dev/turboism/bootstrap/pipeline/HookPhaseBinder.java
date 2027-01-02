package dev.turboism.bootstrap.pipeline;

import dev.turboism.bootstrap.pipeline.BootstrapThreadFactory.PhaseExecutor;
import dev.turboism.bootstrap.pipeline.BootstrapThreadFactory.WaitStatus;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.HookInstallCostProbe.PhaseTotals;
import dev.turboism.bootstrap.weave.LoadedBytesCache;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Handles target pre-capture and concurrent or sequential hook binding for one phase of
 * {@link HookInstallPipeline}.
 */
final class HookPhaseBinder {

    private final HookInstallPipeline pipeline;

    HookPhaseBinder(final HookInstallPipeline pipeline) {
        this.pipeline = pipeline;
    }

    /**
     * Warms the phase-scoped {@link LoadedBytesCache} in one batched retransformation across all
     * admitted contributors before concurrent binding begins. Unloaded or unmodifiable classes are
     * skipped here so the owning installer handles them fail-closed during binding.
     */
    private void precapturePhaseTargets(
            final HookContributor.Phase phase,
            final List<HookContributor> ordered,
            final HookEnvironment environment,
            final PhaseTotals phaseCost,
            final PhaseExecutor phaseExecutor) {
        final long precaptureStartedAt = System.nanoTime();
        try {
            final var rawInstrumentation = environment.instrumentation();
            if (rawInstrumentation == null
                    || !rawInstrumentation.isRetransformClassesSupported()
                    || ordered.isEmpty()) {
                return;
            }
            final List<HookContributor> precaptureContributors = ordered.stream()
                    .filter(HookContributor::hasPrecaptureTargets)
                    .toList();
            if (precaptureContributors.isEmpty()) {
                return;
            }
            final Set<Class<?>> unionTargets = new LinkedHashSet<>();
            if (precaptureContributors.size() == 1) {
                final HookContributor single = precaptureContributors.get(0);
                HookInstallCostProbe.begin();
                try {
                    addModifiableTargets(rawInstrumentation, readPrecaptureTargets(single, environment), unionTargets);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    RuntimeDiagnostics.debug(
                            "bootstrap",
                            "Turboism phase pre-capture skipped contributor " + single.id() + ": "
                                    + failure.getClass().getSimpleName());
                } finally {
                    phaseCost.recordProbeTotals();
                }
            } else {
                final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
                final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
                final List<Future<Collection<Class<?>>>> futures = new CopyOnWriteArrayList<>();
                final ExecutorService pool = phaseExecutor.executor();
                for (final HookContributor contributor : precaptureContributors) {
                    if (fatalFailure.get() != null) {
                        break;
                    }
                    futures.add(pool.submit(() -> {
                        HookInstallCostProbe.begin();
                        try (ArtifactJarSession ignoredSession = ArtifactJarSession.join(parentScope)) {
                            return readPrecaptureTargets(contributor, environment);
                        } catch (Throwable failure) {
                            // @containment-exempt: records first fatal failure and cancels siblings before rethrowing
                            // via FatalErrors.rethrowIfFatal
                            if (FatalErrors.isFatal(failure)) {
                                fatalFailure.compareAndSet(null, failure);
                                BootstrapThreadFactory.cancelAll(futures);
                                pool.shutdownNow();
                            }
                            FatalErrors.rethrowIfFatal(failure);
                            RuntimeDiagnostics.debug(
                                    "bootstrap",
                                    "Turboism phase pre-capture skipped contributor " + contributor.id() + ": "
                                            + failure.getClass().getSimpleName());
                            return List.of();
                        } finally {
                            phaseCost.recordProbeTotals();
                        }
                    }));
                }
                final List<Collection<Class<?>>> collected = new ArrayList<>(futures.size());
                final WaitStatus status = BootstrapThreadFactory.awaitFutures(
                        futures, pipeline.prepareTimeoutNanos, fatalFailure, collected, List.of());
                if (status != WaitStatus.COMPLETED) {
                    BootstrapThreadFactory.cancelAll(futures);
                    phaseExecutor.shutdownNowAndAwaitQuiesce(pipeline.prepareQuiesceNanos);
                    final Throwable fatal = fatalFailure.get();
                    if (fatal != null) {
                        throw FatalErrors.propagate(fatal);
                    }
                    RuntimeDiagnostics.debug(
                            "bootstrap",
                            "Turboism phase pre-capture "
                                    + (status == WaitStatus.TIMED_OUT ? "timed out" : "interrupted")
                                    + "; falling back to per-hook capture for " + phase);
                    return;
                }
                // Merge in manifest declaration order so unionTargets is deterministic.
                for (final Collection<Class<?>> declared : collected) {
                    addModifiableTargets(rawInstrumentation, declared, unionTargets);
                }
            }
            if (unionTargets.isEmpty()) {
                return;
            }
            final HookEnvironment precaptureEnv = environment.forHook("TURBOISM_PHASE_PRECAPTURE_" + phase);
            HookInstallCostProbe.begin();
            try {
                VerifiedHookInstallerSupport.captureLoadedBytes(
                        precaptureEnv.instrumentation(),
                        unionTargets,
                        null,
                        "phase pre-capture inspection absent",
                        null);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.debug(
                        "bootstrap",
                        "Turboism phase pre-capture fell back to per-hook capture for " + phase + ": "
                                + failure.getClass().getSimpleName());
            } finally {
                phaseCost.recordProbeTotals();
            }
        } finally {
            phaseCost.precaptureNanos.addAndGet(System.nanoTime() - precaptureStartedAt);
        }
    }

    private static Collection<Class<?>> readPrecaptureTargets(
            final HookContributor contributor, final HookEnvironment environment) {
        if (NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment) != null
                || !contributor.admitted(environment)) {
            return List.of();
        }
        final Collection<Class<?>> declared = contributor.precaptureTargets(environment);
        return declared == null || declared.isEmpty() ? List.of() : List.copyOf(declared);
    }

    private static void addModifiableTargets(
            final java.lang.instrument.Instrumentation rawInstrumentation,
            final Collection<Class<?>> declared,
            final Set<Class<?>> unionTargets) {
        if (declared == null || declared.isEmpty()) {
            return;
        }
        for (final Class<?> type : declared) {
            if (type != null && rawInstrumentation.isModifiableClass(type)) {
                unionTargets.add(type);
            }
        }
    }

    /**
     * Binds every hook of one phase. Contributors that defer their weave bind concurrently, because
     * bridge construction is independent per hook; {@link HookContributor.Phase#RUNTIME_STARTED}
     * serial contributors also open a deferred weave batch so their retransformations coalesce into
     * one phase-level safepoint while keeping serial preparation order.
     */
    Map<HookContributor, HookInstallPipeline.BoundHook> bindPhaseHooks(
            final HookContributor.Phase phase,
            final List<HookContributor> ordered,
            final HookEnvironment environment,
            final PhaseTotals phaseCost,
            final PhaseExecutor phaseExecutor) {
        precapturePhaseTargets(phase, ordered, environment, phaseCost, phaseExecutor);
        final long bindStartedAt = System.nanoTime();
        try {
            final Map<HookContributor, HookInstallPipeline.BoundHook> bound = new IdentityHashMap<>();
            final List<HookContributor> parallel = new ArrayList<>();
            for (HookContributor contributor : ordered) {
                if (contributor.defersWeave()) {
                    parallel.add(contributor);
                }
            }
            if (parallel.size() > 1) {
                bindConcurrently(parallel, environment, bound, phaseCost, phaseExecutor);
            } else {
                for (HookContributor contributor : parallel) {
                    try (WeaveDeferral.Batch batch = WeaveDeferral.begin(true)) {
                        bindHook(contributor, environment, bound, batch, phaseCost);
                    }
                }
            }
            final boolean batchSerialWeaves = phase == HookContributor.Phase.RUNTIME_STARTED;
            for (HookContributor contributor : ordered) {
                if (!contributor.defersWeave()) {
                    if (batchSerialWeaves) {
                        try (WeaveDeferral.Batch batch = WeaveDeferral.begin(false)) {
                            bindHook(contributor, environment, bound, batch, phaseCost);
                        }
                    } else {
                        bindHook(contributor, environment, bound, null, phaseCost);
                    }
                }
            }
            return bound;
        } finally {
            phaseCost.bindNanos.addAndGet(System.nanoTime() - bindStartedAt);
        }
    }

    private void bindConcurrently(
            final List<HookContributor> contributors,
            final HookEnvironment environment,
            final Map<HookContributor, HookInstallPipeline.BoundHook> bound,
            final PhaseTotals phaseCost,
            final PhaseExecutor phaseExecutor) {
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
        final List<Future<?>> futures = new CopyOnWriteArrayList<>();
        final ExecutorService pool = phaseExecutor.executor();
        for (final HookContributor contributor : contributors) {
            if (fatalFailure.get() != null) {
                break;
            }
            futures.add(pool.submit(() -> {
                try (WeaveDeferral.Batch batch = WeaveDeferral.begin(true);
                        ArtifactJarSession ignoredSession = ArtifactJarSession.join(parentScope)) {
                    bindHook(contributor, environment, bound, batch, phaseCost);
                } catch (Throwable failure) {
                    // @containment-exempt: records first fatal failure and cancels siblings before rethrowing via
                    // FatalErrors.rethrowIfFatal
                    if (FatalErrors.isFatal(failure)) {
                        fatalFailure.compareAndSet(null, failure);
                        BootstrapThreadFactory.cancelAll(futures);
                        pool.shutdownNow();
                    }
                    FatalErrors.rethrowIfFatal(failure);
                    // The weave stage reports the failure through the hook's own protocol; a
                    // failed bind leaves the hook uninstalled, never half-registered.
                    RuntimeDiagnostics.warn("bootstrap", "Turboism hook bind failed safely: " + contributor.id());
                }
            }));
        }
        final WaitStatus status = BootstrapThreadFactory.awaitFutures(
                futures,
                TimeUnit.MINUTES.toNanos(HookInstallPipeline.PARALLEL_BIND_TIMEOUT_MINUTES),
                fatalFailure,
                null,
                null);
        if (status != WaitStatus.COMPLETED) {
            BootstrapThreadFactory.cancelAll(futures);
            phaseExecutor.shutdownNowAndAwaitQuiesce(pipeline.prepareQuiesceNanos);
            final Throwable fatal = fatalFailure.get();
            if (fatal != null) {
                throw FatalErrors.propagate(fatal);
            }
        }
    }

    private void bindHook(
            final HookContributor contributor,
            final HookEnvironment environment,
            final Map<HookContributor, HookInstallPipeline.BoundHook> bound,
            final WeaveDeferral.Batch batch,
            final PhaseTotals phaseCost) {
        final PhaseTotals previous = HookInstallPipeline.ACTIVE_PHASE_COST.get();
        HookInstallPipeline.ACTIVE_PHASE_COST.set(phaseCost);
        try {
            if (!pipeline.installPhaseHook(contributor, environment)) {
                return;
            }
        } finally {
            if (previous == null) {
                HookInstallPipeline.ACTIVE_PHASE_COST.remove();
            } else {
                HookInstallPipeline.ACTIVE_PHASE_COST.set(previous);
            }
        }
        synchronized (bound) {
            bound.put(contributor, boundHook(contributor, batch));
        }
    }

    /**
     * Captures the weaves a binding pass recorded, so the phase owns the weave order.
     *
     * @param contributor the hook the pass installed
     * @param batch the batch the pass opened, or {@code null} when the weave already ran inline
     * @return the bound hook this phase weaves later
     */
    private static HookInstallPipeline.BoundHook boundHook(
            final HookContributor contributor, final WeaveDeferral.Batch batch) {
        if (batch == null) {
            return new HookInstallPipeline.BoundHook(contributor, List.of(), List.of());
        }
        return new HookInstallPipeline.BoundHook(contributor, batch.weaves(), batch.afterWeave());
    }
}
