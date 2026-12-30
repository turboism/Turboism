package dev.turboism.bootstrap;

import dev.turboism.bootstrap.installer.VerifiedDeferredGlErrorCheckInstaller;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Schedules the hook phases of one launch: which contributors bind, in which order they weave, and
 * how many retransformation calls the JVM sees.
 *
 * <p>The agent supplies the manifest, the per-phase {@link HookEnvironment}, the registry that owns
 * the install handles, and its log routing. This class owns the rest of the schedule: concurrent
 * binding of deferred weaves, ordered weaving, batch-retransform eligibility, deferred post-weave
 * callbacks, and per-hook containment. JVM retransformation enters through {@link WeaveRetransform},
 * so the schedule runs against a fake gateway in tests.</p>
 *
 * <p>{@link NativeOptimizationPolicy#startupPolicyRefusal} decides the startup-policy gate, so this
 * class schedules hooks and never interprets the kill-switch list or safe mode itself.</p>
 */
final class HookInstallPipeline {

    /** Installs slower than this are named at INFO; a routine install stays at DEBUG. */
    private static final long SLOW_HOOK_INSTALL_MILLIS = 150L;
    /** System property allowing explicit override of per-phase worker concurrency. */
    static final String PHASE_THREADS_PROPERTY = "turboism.bootstrap.hookPhaseThreads";
    /** Minimum adaptive concurrency when more than one work item is scheduled concurrently. */
    private static final int MIN_ADAPTIVE_PHASE_THREADS = 2;
    /** Upper bound on adaptive concurrency; each worker joins the shared archive session. */
    private static final int MAX_ADAPTIVE_PHASE_THREADS = 16;
    /** Upper bound on explicit system-property concurrency overrides. */
    private static final int MAX_OVERRIDE_PHASE_THREADS = 32;
    /** Bound on how long the weave stage waits for binding passes. */
    private static final long PARALLEL_BIND_TIMEOUT_MINUTES = 5L;
    /** Bound on how long parallel preparation waits for cancelled workers to quiesce. */
    private static final long PARALLEL_PREPARE_QUIESCE_SECONDS = 30L;
    /** Thread-name prefix of the shared per-phase hook worker lane. */
    private static final String PHASE_THREAD_PREFIX = "turboism-hook-phase";

    private final Supplier<HookRegistry> registry;
    private final Consumer<String> info;
    private final Consumer<String> warn;
    private final WeaveRetransform retransform;
    private final long prepareTimeoutNanos;
    private final long prepareQuiesceNanos;

    private HookInstallPipeline(
            final Supplier<HookRegistry> registry,
            final Consumer<String> info,
            final Consumer<String> warn,
            final WeaveRetransform retransform,
            final long prepareTimeoutNanos,
            final long prepareQuiesceNanos) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.info = Objects.requireNonNull(info, "info");
        this.warn = Objects.requireNonNull(warn, "warn");
        this.retransform = Objects.requireNonNull(retransform, "retransform");
        this.prepareTimeoutNanos = prepareTimeoutNanos;
        this.prepareQuiesceNanos = prepareQuiesceNanos;
    }

    /**
     * Composes the pipeline of one launch.
     *
     * @param registry the handles this launch enrolled, read per call so a rollback sees later passes
     * @param info receives INFO protocol lines
     * @param warn receives WARN protocol lines
     * @param retransform the JVM retransformation seam; production passes
     *     {@link WeaveRetransform#instrumentation()}
     * @return the pipeline of this launch
     */
    static HookInstallPipeline create(
            final Supplier<HookRegistry> registry,
            final Consumer<String> info,
            final Consumer<String> warn,
            final WeaveRetransform retransform) {
        return new HookInstallPipeline(
                registry,
                info,
                warn,
                retransform,
                TimeUnit.MINUTES.toNanos(PARALLEL_BIND_TIMEOUT_MINUTES),
                TimeUnit.SECONDS.toNanos(PARALLEL_PREPARE_QUIESCE_SECONDS));
    }

    /** Package-private test hook allowing deterministic short parallel-prepare timeout/quiesce bounds. */
    HookInstallPipeline withPrepareTimeouts(final long timeoutNanos, final long quiesceNanos) {
        return new HookInstallPipeline(registry, info, warn, retransform, timeoutNanos, quiesceNanos);
    }

    /**
     * Resolves the bounded adaptive worker count for a hook phase from available CPU cores, with an
     * optional explicit system property override ({@value #PHASE_THREADS_PROPERTY}).
     */
    static int resolvePhaseThreadCount(final int workItems) {
        return resolvePhaseThreadCount(
                workItems, Runtime.getRuntime().availableProcessors(), System.getProperty(PHASE_THREADS_PROPERTY));
    }

    static int resolvePhaseThreadCount(
            final int workItems, final int availableProcessors, final String overrideProperty) {
        if (workItems <= 1) {
            return 1;
        }
        final int defaultBound = Math.max(
                MIN_ADAPTIVE_PHASE_THREADS, Math.min(Math.max(1, availableProcessors), MAX_ADAPTIVE_PHASE_THREADS));
        final int configured = parseThreadOverride(overrideProperty, defaultBound);
        return Math.min(Math.max(1, configured), workItems);
    }

    private static int parseThreadOverride(final String raw, final int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            final int parsed = Integer.parseInt(raw.trim());
            if (parsed <= 0) {
                return fallback;
            }
            return Math.min(parsed, MAX_OVERRIDE_PHASE_THREADS);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /**
     * Binds and weaves every contributor of one phase, in manifest declaration order.
     *
     * @param contributors the whole manifest, so the phase line can report its installed share
     * @param phase the phase to install
     * @param environment the environment of that phase
     * @return the installed contributors, in declaration order
     */
    List<HookContributor> installPhase(
            final List<HookContributor> contributors,
            final HookContributor.Phase phase,
            final HookEnvironment environment) {
        final long phaseStartedAt = System.nanoTime();
        final List<HookContributor> ordered = new ArrayList<>();
        for (HookContributor contributor : contributors) {
            if (contributor.phase() == phase) {
                ordered.add(contributor);
            }
        }
        final PhaseCostAccumulator phaseCost = new PhaseCostAccumulator();
        final PhaseExecutor phaseExecutor = new PhaseExecutor(ordered.size(), prepareQuiesceNanos);
        final Map<HookContributor, BoundHook> bound;
        final List<HookContributor> installed;
        try {
            bound = bindPhaseHooks(phase, ordered, environment, phaseCost, phaseExecutor);
            installed = weavePhaseHooks(ordered, bound, environment, phaseCost, phaseExecutor);
        } finally {
            try {
                phaseExecutor.close();
            } finally {
                environment.endPhase();
            }
        }
        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - phaseStartedAt);
        final long loadedCaptures = phaseCost.loadedCaptures.get();
        final long loadedCaptureMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.loadedCaptureNanos.get());
        final long referenceReads = phaseCost.referenceReads.get();
        final long referenceReadMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.referenceReadNanos.get());
        final long prepareMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.prepareNanos.get());
        final long precaptureMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.precaptureNanos.get());
        final long bindMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.bindNanos.get());
        final long prepareWallMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.prepareWallNanos.get());
        final long retransformMs = TimeUnit.NANOSECONDS.toMillis(phaseCost.retransformNanos.get());
        final long batchRetransforms = phaseCost.batchRetransforms.get();
        environment
                .startupTimeline()
                .ifPresent(timeline -> timeline.recordHookPhase(
                        phase.name(),
                        elapsedMs,
                        loadedCaptures,
                        loadedCaptureMs,
                        batchRetransforms,
                        precaptureMs,
                        bindMs,
                        prepareWallMs,
                        retransformMs,
                        referenceReads,
                        referenceReadMs));
        // Hook installation runs before the runtime exists, so its cost is invisible to the
        // runtime's phase timer even though every launch pays it.
        info.accept("Turboism hook phase " + phase + " completed: installed=" + installed.size() + " of "
                + contributors.size() + " elapsedMs=" + elapsedMs
                + " precaptureMs=" + precaptureMs
                + " bindMs=" + bindMs
                + " prepareWallMs=" + prepareWallMs
                + " retransformMs=" + retransformMs
                + " loadedCaptures=" + loadedCaptures
                + " loadedCaptureMs=" + loadedCaptureMs
                + " referenceReads=" + referenceReads
                + " referenceReadMs=" + referenceReadMs
                + " prepareMs=" + prepareMs
                + " batchRetransforms=" + batchRetransforms);
        return installed;
    }

    /**
     * Settles the hooks that installed earlier, then installs the runtime-started phase: an absent
     * hook withdraws its capabilities, a premain hook waits for its bridge, and a host-resolved hook
     * binds now.
     *
     * @param contributors the whole manifest
     * @param installed the hooks that installed in earlier phases
     * @param environment the environment of the RUNTIME_STARTED phase
     */
    void beforePlugins(
            final List<HookContributor> contributors,
            final List<HookContributor> installed,
            final HookEnvironment environment) {
        prepareEarlyHooks(
                contributors,
                installed,
                contributor -> disableHookCapabilities(contributor, environment),
                contributor -> deferCapabilities(contributor, environment),
                contributor -> bindRuntimeHook(contributor, environment));
        installPhase(contributors, HookContributor.Phase.RUNTIME_STARTED, environment);
    }

    /**
     * Binds the premain hooks once plugin-dependent bridges exist.
     *
     * @param installed the hooks that installed before the runtime started
     * @param environment the environment of the RUNTIME_STARTED phase
     */
    void afterPlugins(final List<HookContributor> installed, final HookEnvironment environment) {
        for (HookContributor contributor : installed) {
            if (contributor.phase() == HookContributor.Phase.PREMAIN) {
                bindRuntimeHook(contributor, environment);
            }
        }
    }

    /**
     * Divides the installed manifest between the phases that still owe work.
     *
     * <p>The full manifest is required, including hooks that did not install. Consumers initialize
     * after this pass, while successful premain hooks stay pending until their plugin-dependent bridge
     * binds in the after-plugins callback.</p>
     *
     * @param contributors the whole manifest
     * @param installed the hooks that installed in earlier phases
     * @param unavailable receives every hook that is not installed
     * @param pending receives installed premain hooks that bind after plugins load
     * @param bind receives installed hooks that bind now
     */
    static void prepareEarlyHooks(
            final List<HookContributor> contributors,
            final List<HookContributor> installed,
            final Consumer<HookContributor> unavailable,
            final Consumer<HookContributor> pending,
            final Consumer<HookContributor> bind) {
        for (final HookContributor contributor : contributors) {
            if (contributor.phase() == HookContributor.Phase.RUNTIME_STARTED) continue;
            if (!installed.contains(contributor)) {
                unavailable.accept(contributor);
            } else if (contributor.phase() == HookContributor.Phase.PREMAIN) {
                pending.accept(contributor);
            } else {
                bind.accept(contributor);
            }
        }
    }

    /** One hook that bound its weave and waits for the phase thread to run it. */
    private record BoundHook(HookContributor contributor, List<DeferredWeave> deferred, List<Runnable> afterWeave) {}

    /** Thread-safe per-phase telemetry accumulated across pre-capture, bind workers, and weave. */
    private static final class PhaseCostAccumulator {
        private final AtomicLong loadedCaptures = new AtomicLong();
        private final AtomicLong loadedCaptureNanos = new AtomicLong();
        private final AtomicLong referenceReads = new AtomicLong();
        private final AtomicLong referenceReadNanos = new AtomicLong();
        private final AtomicLong prepareNanos = new AtomicLong();
        private final AtomicLong precaptureNanos = new AtomicLong();
        private final AtomicLong bindNanos = new AtomicLong();
        private final AtomicLong prepareWallNanos = new AtomicLong();
        private final AtomicLong retransformNanos = new AtomicLong();
        private final AtomicLong batchRetransforms = new AtomicLong();

        private void recordProbeTotals() {
            final long captures = HookInstallCostProbe.loadedCaptures();
            final long captureNanos = HookInstallCostProbe.loadedCaptureNanos();
            if (captures > 0L) {
                loadedCaptures.addAndGet(captures);
                loadedCaptureNanos.addAndGet(captureNanos);
            }
            final long refs = HookInstallCostProbe.referenceReads();
            final long refNanos = HookInstallCostProbe.referenceReadNanos();
            if (refs > 0L) {
                referenceReads.addAndGet(refs);
                referenceReadNanos.addAndGet(refNanos);
            }
            final long prepNanos = HookInstallCostProbe.stepNanos("prepareMs");
            if (prepNanos > 0L) {
                prepareNanos.addAndGet(prepNanos);
            }
        }
    }

    /**
     * Phase-scoped shared adaptive worker pool reused across concurrent pre-capture, concurrent
     * binding, and concurrent read-only preparation within a single {@link #installPhase} pass.
     */
    private static final class PhaseExecutor {
        private final int maxWorkItems;
        private final long defaultQuiesceNanos;
        private ExecutorService pool;

        private PhaseExecutor(final int maxWorkItems, final long defaultQuiesceNanos) {
            this.maxWorkItems = Math.max(1, maxWorkItems);
            this.defaultQuiesceNanos = defaultQuiesceNanos;
        }

        private ExecutorService executor() {
            if (pool == null) {
                final int workers = resolvePhaseThreadCount(maxWorkItems);
                final int queueCapacity = Math.max(maxWorkItems * 2, 16);
                pool = RuntimeThreads.fixedLane(
                        workers,
                        queueCapacity,
                        RuntimeThreads.daemonThreads(
                                PHASE_THREAD_PREFIX, RuntimeThreads.contextClassLoader(HookInstallPipeline.class)));
            }
            return pool;
        }

        private boolean shutdownAndAwaitQuiesce(final long quiesceNanos) {
            final ExecutorService active = pool;
            if (active == null) {
                return true;
            }
            active.shutdown();
            return awaitPoolQuiesce(active, quiesceNanos);
        }

        private boolean shutdownNowAndAwaitQuiesce(final long quiesceNanos) {
            final ExecutorService active = pool;
            if (active == null) {
                return true;
            }
            active.shutdownNow();
            final boolean terminated = awaitPoolQuiesce(active, quiesceNanos);
            if (terminated) {
                pool = null;
            }
            return terminated;
        }

        private void close() {
            final ExecutorService active = pool;
            if (active == null) {
                return;
            }
            if (!active.isShutdown()) {
                active.shutdown();
            }
            if (!awaitPoolQuiesce(active, defaultQuiesceNanos)) {
                active.shutdownNow();
                awaitPoolQuiesce(active, defaultQuiesceNanos);
            }
            pool = null;
        }
    }

    /** Active phase cost accumulator for the calling bind thread. */
    private static final ThreadLocal<PhaseCostAccumulator> ACTIVE_PHASE_COST = new ThreadLocal<>();

    /**
     * Warms the phase-scoped {@link LoadedBytesCache} in one batched retransformation across all
     * admitted contributors before concurrent binding begins. Unloaded or unmodifiable classes are
     * skipped here so the owning installer handles them fail-closed during binding.
     */
    private void precapturePhaseTargets(
            final HookContributor.Phase phase,
            final List<HookContributor> ordered,
            final HookEnvironment environment,
            final PhaseCostAccumulator phaseCost,
            final PhaseExecutor phaseExecutor) {
        final long precaptureStartedAt = System.nanoTime();
        try {
            final var rawInstrumentation = environment.instrumentation();
            if (rawInstrumentation == null
                    || !rawInstrumentation.isRetransformClassesSupported()
                    || ordered.isEmpty()) {
                return;
            }
            final Set<Class<?>> unionTargets = new LinkedHashSet<>();
            if (ordered.size() == 1) {
                collectContributorPrecaptureTargets(
                        ordered.get(0), environment, rawInstrumentation, unionTargets, phaseCost);
            } else {
                final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
                final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
                final List<Future<Collection<Class<?>>>> futures = new CopyOnWriteArrayList<>();
                final ExecutorService pool = phaseExecutor.executor();
                boolean timedOut = false;
                boolean interrupted = false;
                for (final HookContributor contributor : ordered) {
                    if (fatalFailure.get() != null) {
                        break;
                    }
                    futures.add(pool.submit(() -> {
                        HookInstallCostProbe.begin();
                        try (ArtifactJarSession ignoredSession = ArtifactJarSession.join(parentScope)) {
                            if (NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment) != null
                                    || !contributor.admitted(environment)) {
                                return List.of();
                            }
                            final Collection<Class<?>> declared = contributor.precaptureTargets(environment);
                            return declared == null || declared.isEmpty() ? List.of() : List.copyOf(declared);
                        } catch (Throwable failure) {
                            // @containment-exempt: records first fatal failure and cancels siblings before rethrowing
                            // via FatalErrors.rethrowIfFatal
                            if (FatalErrors.isFatal(failure)) {
                                fatalFailure.compareAndSet(null, failure);
                                cancelAll(futures);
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
                if (fatalFailure.get() != null) {
                    cancelAll(futures);
                }
                final long deadlineNanos = System.nanoTime() + prepareTimeoutNanos;
                final List<Collection<Class<?>>> collected = new ArrayList<>(futures.size());
                for (final Future<Collection<Class<?>>> future : futures) {
                    if (fatalFailure.get() != null) {
                        break;
                    }
                    final long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        timedOut = true;
                        break;
                    }
                    try {
                        collected.add(future.get(remainingNanos, TimeUnit.NANOSECONDS));
                    } catch (TimeoutException timeout) {
                        timedOut = true;
                        break;
                    } catch (InterruptedException ie) {
                        interrupted = true;
                        Thread.currentThread().interrupt();
                        break;
                    } catch (CancellationException | ExecutionException ignored) {
                        collected.add(List.of());
                    }
                }
                if (fatalFailure.get() != null || timedOut || interrupted) {
                    cancelAll(futures);
                    phaseExecutor.shutdownNowAndAwaitQuiesce(prepareQuiesceNanos);
                    final Throwable fatal = fatalFailure.get();
                    if (fatal != null) {
                        throw FatalErrors.propagate(fatal);
                    }
                    RuntimeDiagnostics.debug(
                            "bootstrap",
                            "Turboism phase pre-capture " + (timedOut ? "timed out" : "interrupted")
                                    + "; falling back to per-hook capture for " + phase);
                    return;
                }
                // Merge in manifest declaration order so unionTargets is deterministic.
                for (final Collection<Class<?>> declared : collected) {
                    if (declared == null || declared.isEmpty()) {
                        continue;
                    }
                    for (final Class<?> type : declared) {
                        if (type != null && rawInstrumentation.isModifiableClass(type)) {
                            unionTargets.add(type);
                        }
                    }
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

    private static void collectContributorPrecaptureTargets(
            final HookContributor contributor,
            final HookEnvironment environment,
            final java.lang.instrument.Instrumentation rawInstrumentation,
            final Set<Class<?>> unionTargets,
            final PhaseCostAccumulator phaseCost) {
        HookInstallCostProbe.begin();
        try {
            if (NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment) != null
                    || !contributor.admitted(environment)) {
                return;
            }
            final Collection<Class<?>> declared = contributor.precaptureTargets(environment);
            if (declared == null || declared.isEmpty()) {
                return;
            }
            for (final Class<?> type : declared) {
                if (type != null && rawInstrumentation.isModifiableClass(type)) {
                    unionTargets.add(type);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.debug(
                    "bootstrap",
                    "Turboism phase pre-capture skipped contributor " + contributor.id() + ": "
                            + failure.getClass().getSimpleName());
        } finally {
            phaseCost.recordProbeTotals();
        }
    }

    /**
     * Binds every hook of one phase. Contributors that defer their weave bind concurrently, because
     * bridge construction is independent per hook; {@link HookContributor.Phase#RUNTIME_STARTED}
     * serial contributors also open a deferred weave batch so their retransformations coalesce into
     * one phase-level safepoint while keeping serial preparation order.
     */
    private Map<HookContributor, BoundHook> bindPhaseHooks(
            final HookContributor.Phase phase,
            final List<HookContributor> ordered,
            final HookEnvironment environment,
            final PhaseCostAccumulator phaseCost,
            final PhaseExecutor phaseExecutor) {
        precapturePhaseTargets(phase, ordered, environment, phaseCost, phaseExecutor);
        final long bindStartedAt = System.nanoTime();
        try {
            final Map<HookContributor, BoundHook> bound = new IdentityHashMap<>();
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
            final Map<HookContributor, BoundHook> bound,
            final PhaseCostAccumulator phaseCost,
            final PhaseExecutor phaseExecutor) {
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
        final List<Future<?>> futures = new CopyOnWriteArrayList<>();
        final ExecutorService pool = phaseExecutor.executor();
        boolean timedOut = false;
        boolean interrupted = false;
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
                        cancelAll(futures);
                        pool.shutdownNow();
                    }
                    FatalErrors.rethrowIfFatal(failure);
                    // The weave stage reports the failure through the hook's own protocol; a
                    // failed bind leaves the hook uninstalled, never half-registered.
                    RuntimeDiagnostics.warn("bootstrap", "Turboism hook bind failed safely: " + contributor.id());
                }
            }));
        }
        if (fatalFailure.get() != null) {
            cancelAll(futures);
        }
        final long deadlineNanos = System.nanoTime() + TimeUnit.MINUTES.toNanos(PARALLEL_BIND_TIMEOUT_MINUTES);
        for (final Future<?> future : futures) {
            if (fatalFailure.get() != null) {
                break;
            }
            final long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                timedOut = true;
                break;
            }
            try {
                future.get(remainingNanos, TimeUnit.NANOSECONDS);
            } catch (TimeoutException timeout) {
                timedOut = true;
                break;
            } catch (InterruptedException ie) {
                interrupted = true;
                Thread.currentThread().interrupt();
                break;
            } catch (CancellationException | ExecutionException ignored) {
                // Worker already recorded fatalFailure or logged non-fatal containment warning.
            }
        }
        if (fatalFailure.get() != null || timedOut || interrupted) {
            cancelAll(futures);
            phaseExecutor.shutdownNowAndAwaitQuiesce(prepareQuiesceNanos);
            final Throwable fatal = fatalFailure.get();
            if (fatal != null) {
                throw FatalErrors.propagate(fatal);
            }
        }
    }

    private void bindHook(
            final HookContributor contributor,
            final HookEnvironment environment,
            final Map<HookContributor, BoundHook> bound,
            final WeaveDeferral.Batch batch,
            final PhaseCostAccumulator phaseCost) {
        final PhaseCostAccumulator previous = ACTIVE_PHASE_COST.get();
        ACTIVE_PHASE_COST.set(phaseCost);
        try {
            if (!installPhaseHook(contributor, environment)) {
                return;
            }
        } finally {
            if (previous == null) {
                ACTIVE_PHASE_COST.remove();
            } else {
                ACTIVE_PHASE_COST.set(previous);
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
    private static BoundHook boundHook(final HookContributor contributor, final WeaveDeferral.Batch batch) {
        if (batch == null) {
            return new BoundHook(contributor, List.of(), List.of());
        }
        return new BoundHook(contributor, batch.weaves(), batch.afterWeave());
    }

    /**
     * Weaves deferred hooks of one phase in declaration order, combining their retransformations
     * into one JVM safepoint when multiple hooks share the same instrumentation.
     */
    private List<HookContributor> weavePhaseHooks(
            final List<HookContributor> ordered,
            final Map<HookContributor, BoundHook> bound,
            final HookEnvironment environment,
            final PhaseCostAccumulator phaseCost,
            final PhaseExecutor phaseExecutor) {
        final List<BoundHook> deferredOrder = new ArrayList<>();
        for (HookContributor contributor : ordered) {
            final BoundHook pending = bound.get(contributor);
            if (pending != null && !pending.deferred().isEmpty()) {
                deferredOrder.add(pending);
            }
        }
        final Optional<WeaveRetransform.Gateway> batchGateway =
                deferredOrder.size() <= 1 ? Optional.empty() : retransform.gatewayFor(deferredWeaves(deferredOrder));
        if (batchGateway.isEmpty()) {
            final List<HookContributor> installed = new ArrayList<>();
            final long inlineWeaveStartedAt = System.nanoTime();
            HookInstallCostProbe.begin();
            try {
                for (HookContributor contributor : ordered) {
                    final BoundHook pending = bound.get(contributor);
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
        final List<BoundHook> parallelPrepare = new ArrayList<>();
        for (BoundHook pending : deferredOrder) {
            if (isParallelPrepareEligible(pending)) {
                parallelPrepare.add(pending);
            }
        }
        final Map<BoundHook, Throwable> prepareFailures = new IdentityHashMap<>();
        final List<BoundHook> preparedHooks = new ArrayList<>(deferredOrder.size());
        final Set<Class<?>> batchTargets = new LinkedHashSet<>();
        final long prepareWallStartedAt = System.nanoTime();
        try {
            if (parallelPrepare.size() > 1) {
                final PrepareOutcome outcome =
                        prepareConcurrently(parallelPrepare, prepareFailures, phaseCost, phaseExecutor);
                if (outcome != PrepareOutcome.COMPLETED) {
                    for (final BoundHook pending : deferredOrder) {
                        disableHookCapabilities(pending.contributor(), environment);
                        if (outcome == PrepareOutcome.ABORTED_QUIESCED) {
                            registry.get().closeHook(pending.contributor().id(), warn, info);
                        }
                    }
                    final List<HookContributor> installed = new ArrayList<>();
                    for (final HookContributor contributor : ordered) {
                        final BoundHook pending = bound.get(contributor);
                        if (pending != null && pending.deferred().isEmpty()) {
                            installed.add(contributor);
                        }
                    }
                    return installed;
                }
            }
            HookInstallCostProbe.begin();
            try (HookInstrumentation.BatchPrepareScope ignored = HookInstrumentation.beginBatchPrepare()) {
                for (BoundHook pending : deferredOrder) {
                    if (prepareBoundHook(pending, environment, batchTargets, prepareFailures.get(pending))) {
                        preparedHooks.add(pending);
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
                warn.accept("Turboism batched retransform fell back to per-hook weaving: "
                        + failure.getClass().getSimpleName());
            } finally {
                phaseCost.retransformNanos.addAndGet(System.nanoTime() - retransformStartedAt);
            }
        }
        final Set<HookContributor> wovenDeferred = Collections.newSetFromMap(new IdentityHashMap<>());
        if (batchSucceeded) {
            for (BoundHook pending : preparedHooks) {
                if (finishBoundHook(pending, environment)) {
                    wovenDeferred.add(pending.contributor());
                }
            }
        } else {
            // Roll back every prepared registration and replay hooks individually so one broken
            // hook cannot suppress healthy siblings.
            for (int i = preparedHooks.size() - 1; i >= 0; i--) {
                final BoundHook pending = preparedHooks.get(i);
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
                for (BoundHook pending : preparedHooks) {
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
            final BoundHook pending = bound.get(contributor);
            if (pending == null) {
                continue;
            }
            if (pending.deferred().isEmpty() || wovenDeferred.contains(contributor)) {
                installed.add(contributor);
            }
        }
        return installed;
    }

    private static List<DeferredWeave> deferredWeaves(final List<BoundHook> hooks) {
        final List<DeferredWeave> weaves = new ArrayList<>();
        for (BoundHook pending : hooks) {
            weaves.addAll(pending.deferred());
        }
        return weaves;
    }

    private static boolean isParallelPrepareEligible(final BoundHook pending) {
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
            final List<BoundHook> hooks,
            final Map<BoundHook, Throwable> prepareFailures,
            final PhaseCostAccumulator phaseCost,
            final PhaseExecutor phaseExecutor) {
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final AtomicReference<Throwable> fatalFailure = new AtomicReference<>();
        final List<Future<?>> futures = new CopyOnWriteArrayList<>();
        final ExecutorService pool = phaseExecutor.executor();
        boolean timedOut = false;
        boolean interrupted = false;
        boolean terminated = false;
        try {
            for (final BoundHook pending : hooks) {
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
                            cancelAll(futures);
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
            if (fatalFailure.get() != null) {
                cancelAll(futures);
            }
            final long deadlineNanos = System.nanoTime() + prepareTimeoutNanos;
            for (final Future<?> future : futures) {
                if (fatalFailure.get() != null) {
                    break;
                }
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    timedOut = true;
                    break;
                }
                try {
                    future.get(remainingNanos, TimeUnit.NANOSECONDS);
                } catch (TimeoutException timeout) {
                    timedOut = true;
                    break;
                } catch (InterruptedException ie) {
                    interrupted = true;
                    Thread.currentThread().interrupt();
                    break;
                } catch (CancellationException | ExecutionException ignored) {
                    // Worker already recorded fatalFailure or prepareFailures.
                }
            }
        } finally {
            final boolean abort = fatalFailure.get() != null || timedOut || interrupted;
            if (abort) {
                cancelAll(futures);
                terminated = phaseExecutor.shutdownNowAndAwaitQuiesce(prepareQuiesceNanos);
            } else {
                terminated = phaseExecutor.shutdownAndAwaitQuiesce(prepareQuiesceNanos);
            }
        }
        final Throwable fatal = fatalFailure.get();
        if (fatal != null) {
            throw FatalErrors.propagate(fatal);
        }
        if (timedOut || interrupted) {
            final String reason = timedOut ? "timed out" : "interrupted";
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism parallel hook preparation " + reason + " (quiesced=" + terminated
                            + "); aborting deferred weave phase",
                    null);
            warn.accept("Turboism parallel hook preparation " + reason + "; deferred weave phase aborted safely");
            return terminated ? PrepareOutcome.ABORTED_QUIESCED : PrepareOutcome.ABORTED_UNQUIESCED;
        }
        if (!terminated) {
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism parallel hook preparation workers did not quiesce; aborting deferred weave phase",
                    null);
            warn.accept("Turboism parallel hook preparation did not quiesce; deferred weave phase aborted safely");
            return PrepareOutcome.ABORTED_UNQUIESCED;
        }
        return PrepareOutcome.COMPLETED;
    }

    private static void cancelAll(final List<? extends Future<?>> futures) {
        for (final Future<?> future : futures) {
            future.cancel(true);
        }
    }

    private static boolean awaitPoolQuiesce(final ExecutorService pool, final long quiesceNanos) {
        boolean wasInterrupted = Thread.interrupted();
        final long deadlineNanos = System.nanoTime() + Math.max(0L, quiesceNanos);
        try {
            while (true) {
                if (pool.isTerminated()) {
                    return true;
                }
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return pool.isTerminated();
                }
                try {
                    if (pool.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS)) {
                        return true;
                    }
                } catch (InterruptedException ie) {
                    wasInterrupted = true;
                }
            }
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private boolean prepareBoundHook(
            final BoundHook pending,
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
                batchTargets.addAll(weave.prepareAndRegister());
            }
            return true;
        } catch (VerifiedDeferredGlErrorCheckInstaller.SeamRefusalException refusal) {
            handleSeamRefusal(pending, environment, refusal);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            disableHookCapabilities(pending.contributor(), environment);
            registry.get().closeHook(pending.contributor().id(), warn, info);
            return false;
        }
    }

    private boolean finishBoundHook(final BoundHook pending, final HookEnvironment environment) {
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
            disableHookCapabilities(pending.contributor(), environment);
            registry.get().closeHook(pending.contributor().id(), warn, info);
            return false;
        }
    }

    /**
     * Runs the weaves a binding pass deferred, in hook order. A failed weave withdraws the hook the
     * same way an inline installation failure does.
     */
    private boolean weaveBoundHook(final BoundHook pending, final HookEnvironment environment) {
        if (pending.deferred().isEmpty()) {
            return true;
        }
        try {
            for (DeferredWeave weave : pending.deferred()) {
                weave.weave();
            }
            for (Runnable callback : pending.afterWeave()) {
                callback.run();
            }
            return true;
        } catch (VerifiedDeferredGlErrorCheckInstaller.SeamRefusalException refusal) {
            handleSeamRefusal(pending, environment, refusal);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            disableHookCapabilities(pending.contributor(), environment);
            registry.get().closeHook(pending.contributor().id(), warn, info);
            return false;
        }
    }

    private void handleSeamRefusal(
            final BoundHook pending,
            final HookEnvironment environment,
            final VerifiedDeferredGlErrorCheckInstaller.SeamRefusalException refusal) {
        final String line = pending.contributor().id() + " deferred=INACTIVE reason=" + refusal.reason()
                + DeclarativeHooks.MESA_ONLY_RISK;
        if (environment.runtime().isPresent()) {
            environment.runtime().get().warn("bootstrap", line);
        } else {
            RuntimeDiagnostics.warn("bootstrap", line);
        }
        disableHookCapabilities(pending.contributor(), environment);
        registry.get().closeHook(pending.contributor().id(), warn, info);
        if (pending.contributor() instanceof NativeOptimizationHookContributor reported) {
            reported.markDeferredRefusal(refusal.reason());
        }
    }

    /**
     * Installs one hook on the calling thread. The weave runs inline unless the calling thread opened
     * a {@link WeaveDeferral.Batch}; a batch is what lets the phase bind every verified hook before
     * any retransformation runs.
     *
     * @param contributor the hook to install
     * @param environment the environment of the phase that owns this pass
     * @return {@code true} when the hook installed and enrolled its handle
     */
    boolean installPhaseHook(final HookContributor contributor, final HookEnvironment environment) {
        final PhaseCostAccumulator phaseCost = ACTIVE_PHASE_COST.get();
        boolean installed = false;
        try {
            final String refusal = NativeOptimizationPolicy.startupPolicyRefusal(contributor, environment);
            if (refusal != null) {
                warn.accept("Turboism hook disabled by startup policy: " + contributor.id() + " (" + refusal + ")");
                return false;
            }
            if (!contributor.admitted(environment)) {
                return false;
            }
            final long installStartedAt = System.nanoTime();
            HookInstallCostProbe.begin();
            final AutoCloseable handle;
            try {
                handle = contributor.install(environment.forHook(contributor.id()));
            } finally {
                if (phaseCost != null) {
                    phaseCost.recordProbeTotals();
                }
            }
            final long installMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - installStartedAt);
            final String installCost = HookInstallCostProbe.report();
            if (installMillis >= SLOW_HOOK_INSTALL_MILLIS) {
                info.accept("Turboism slow hook install: id=" + contributor.id() + " phase=" + contributor.phase()
                        + " elapsedMs=" + installMillis + " " + installCost);
            } else {
                RuntimeDiagnostics.debug(
                        "bootstrap",
                        "Hook install: id=" + contributor.id() + " phase=" + contributor.phase() + " elapsedMs="
                                + installMillis + " " + installCost);
            }
            if (handle == null) {
                return false;
            }
            registry.get().enroll(contributor, () -> {
                try {
                    handle.close();
                } finally {
                    disableHookCapabilities(contributor, environment);
                }
            });
            installed = true;
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error("bootstrap", "Turboism hook disabled safely: " + contributor.id(), failure);
            return false;
        } finally {
            if (!installed) disableHookCapabilities(contributor, environment);
        }
    }

    /**
     * Binds runtime services into a hook that installed in an earlier phase.
     *
     * @param contributor the hook to bind
     * @param environment the environment of the RUNTIME_STARTED phase
     */
    void bindRuntimeHook(final HookContributor contributor, final HookEnvironment environment) {
        try {
            contributor.bind(environment.forHook(contributor.id()));
            environment.runtime().ifPresent(runtime -> {
                for (final String hookId : contributor.runtimeHookIds()) {
                    runtime.editorModelResolver().completeHookBinding(hookId);
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            disableHookCapabilities(contributor, environment);
            registry.get().closeHook(contributor.id(), warn, info);
            warn.accept("Turboism hook binding disabled safely: " + contributor.id());
        }
    }

    private static void disableHookCapabilities(final HookContributor contributor, final HookEnvironment environment) {
        environment.runtime().ifPresent(runtime -> {
            for (final String hookId : contributor.runtimeHookIds()) {
                runtime.disableEditorCapabilitiesRequiringHook(hookId);
            }
        });
    }

    /**
     * Withholds the Editor capabilities that require this hook's contracts until the bridge binds.
     *
     * @param contributor the hook whose contracts a dependent capability needs
     * @param environment the environment of the RUNTIME_STARTED phase
     */
    private static void deferCapabilities(final HookContributor contributor, final HookEnvironment environment) {
        environment.runtime().ifPresent(runtime -> {
            for (final String hookId : contributor.runtimeHookIds()) {
                runtime.editorModelResolver().deferCapabilitiesRequiringHook(hookId);
            }
        });
    }
}
