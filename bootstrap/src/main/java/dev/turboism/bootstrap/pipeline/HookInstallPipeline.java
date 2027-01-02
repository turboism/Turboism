package dev.turboism.bootstrap.pipeline;

import dev.turboism.bootstrap.pipeline.BootstrapThreadFactory.PhaseExecutor;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.DeferredWeave;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.HookInstallCostProbe.PhaseTotals;
import dev.turboism.bootstrap.weave.WeaveRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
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
public final class HookInstallPipeline {

    /** Installs slower than this are named at INFO; a routine install stays at DEBUG. */
    private static final long SLOW_HOOK_INSTALL_MILLIS = 150L;
    /** System property allowing explicit override of per-phase worker concurrency. */
    static final String PHASE_THREADS_PROPERTY = "turboism.bootstrap.hookPhaseThreads";
    /** Bound on how long the weave stage waits for binding passes. */
    static final long PARALLEL_BIND_TIMEOUT_MINUTES = 5L;
    /** Bound on how long parallel preparation waits for cancelled workers to quiesce. */
    private static final long PARALLEL_PREPARE_QUIESCE_SECONDS = 30L;

    final Supplier<HookRegistry> registry;
    final Consumer<String> info;
    final Consumer<String> warn;
    final WeaveRetransform retransform;
    final long prepareTimeoutNanos;
    final long prepareQuiesceNanos;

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
    public static HookInstallPipeline create(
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

    /**
     * Test hook allowing deterministic short parallel-prepare timeout and quiesce bounds.
     *
     * @param timeoutNanos maximum parallel preparation timeout in nanoseconds
     * @param quiesceNanos maximum post-timeout worker quiescence wait in nanoseconds
     * @return a pipeline copy configured with the specified bounds
     */
    public HookInstallPipeline withPrepareTimeouts(final long timeoutNanos, final long quiesceNanos) {
        return new HookInstallPipeline(registry, info, warn, retransform, timeoutNanos, quiesceNanos);
    }

    /**
     * Resolves the bounded adaptive worker count for a hook phase from available CPU cores, with an
     * optional explicit system property override ({@value #PHASE_THREADS_PROPERTY}).
     *
     * @param workItems number of hook work items scheduled for the phase
     * @return bounded worker thread count
     */
    public static int resolvePhaseThreadCount(final int workItems) {
        return resolvePhaseThreadCount(
                workItems, Runtime.getRuntime().availableProcessors(), System.getProperty(PHASE_THREADS_PROPERTY));
    }

    /**
     * Resolves the bounded adaptive worker count for a hook phase using explicit processor count
     * and override property inputs.
     *
     * @param workItems number of hook work items scheduled for the phase
     * @param availableProcessors available CPU processor count
     * @param overrideProperty optional thread-count override string, or {@code null}
     * @return bounded worker thread count
     */
    public static int resolvePhaseThreadCount(
            final int workItems, final int availableProcessors, final String overrideProperty) {
        return BootstrapThreadFactory.resolvePhaseThreadCount(workItems, availableProcessors, overrideProperty);
    }

    /**
     * Binds and weaves every contributor of one phase, in manifest declaration order.
     *
     * @param contributors the whole manifest, so the phase line can report its installed share
     * @param phase the phase to install
     * @param environment the environment of that phase
     * @return the installed contributors, in declaration order
     */
    public List<HookContributor> installPhase(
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
        final PhaseTotals phaseCost = new PhaseTotals();
        final PhaseExecutor phaseExecutor = new PhaseExecutor(ordered.size(), prepareQuiesceNanos);
        final Map<HookContributor, BoundHook> bound;
        final List<HookContributor> installed;
        try {
            bound = new HookPhaseBinder(this).bindPhaseHooks(phase, ordered, environment, phaseCost, phaseExecutor);
            installed =
                    new HookPhaseWeaver(this).weavePhaseHooks(ordered, bound, environment, phaseCost, phaseExecutor);
        } finally {
            try {
                phaseExecutor.close();
            } finally {
                environment.endPhase();
            }
        }
        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - phaseStartedAt);
        // Hook installation runs before the runtime exists, so its cost is invisible to the
        // runtime's phase timer even though every launch pays it.
        info.accept(phaseCost.recordAndFormatCompletion(
                phase.name(), environment.startupTimeline(), installed.size(), contributors.size(), elapsedMs));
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
    public void beforePlugins(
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
    public void afterPlugins(final List<HookContributor> installed, final HookEnvironment environment) {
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
    public static void prepareEarlyHooks(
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
    record BoundHook(HookContributor contributor, List<DeferredWeave> deferred, List<Runnable> afterWeave) {}

    /** Active phase cost accumulator for the calling bind thread. */
    static final ThreadLocal<PhaseTotals> ACTIVE_PHASE_COST = new ThreadLocal<>();

    /**
     * Installs one hook on the calling thread. The weave runs inline unless the calling thread opened
     * a {@code WeaveDeferral.Batch}; a batch is what lets the phase bind every verified hook before
     * any retransformation runs.
     *
     * @param contributor the hook to install
     * @param environment the environment of the phase that owns this pass
     * @return {@code true} when the hook installed and enrolled its handle
     */
    public boolean installPhaseHook(final HookContributor contributor, final HookEnvironment environment) {
        final PhaseTotals phaseCost = ACTIVE_PHASE_COST.get();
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
    public void bindRuntimeHook(final HookContributor contributor, final HookEnvironment environment) {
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

    static void disableHookCapabilities(final HookContributor contributor, final HookEnvironment environment) {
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
