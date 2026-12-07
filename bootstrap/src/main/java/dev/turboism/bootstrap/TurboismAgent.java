package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.bootstrap.KernelRuntimeLauncher.ResolvedHost;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Java-agent entrypoint for the Turboism 0.1 Developer Preview.
 *
 * <p>Install-time hooks are no longer wired here: the agent scans the
 * {@code META-INF/turboism/hooks} manifest, lets each {@link HookContributor}
 * decide its own admission, and forwards install/bind/uninstall through the
 * shared protocol. Verified/fail-closed semantics live in the contributors
 * and their installers, not in this class.</p>
 */
public final class TurboismAgent {

    private static final AtomicBoolean START_REQUESTED = new AtomicBoolean(false);
    private static final AtomicReference<KernelRuntime> RUNTIME = new AtomicReference<>();
    private static final AtomicReference<HookRegistry> HOOKS = new AtomicReference<>(new HookRegistry());

    /** Installs slower than this are named at INFO; a routine install stays at DEBUG. */
    private static final long SLOW_HOOK_INSTALL_MILLIS = 150L;
    /** Upper bound on concurrent binding passes; each worker owns its own archive session. */
    private static final int PARALLEL_BIND_THREADS = 4;
    /** Bound on how long the weave stage waits for binding passes. */
    private static final long PARALLEL_BIND_TIMEOUT_MINUTES = 5L;

    @FunctionalInterface
    interface ShutdownHookRegistrar {
        void register(Thread hook);
    }

    private static final ShutdownHookRegistrar JVM_SHUTDOWN_HOOK_REGISTRAR =
            hook -> Runtime.getRuntime().addShutdownHook(hook);

    private TurboismAgent() {}

    /**
     * Entry point used when attached at JVM startup. This is the supported
     * mode: it runs before Cubism's own classes load, so transformers can
     * still see them.
     */
    public static void premain(final String options, final Instrumentation instrumentation) {
        if (!handshakeBeforeStart(options)) return;
        requestStart(
                StartupSuppressionInstaller.AttachmentMode.PREMAIN,
                options,
                instrumentation,
                JVM_SHUTDOWN_HOOK_REGISTRAR);
    }

    /**
     * Entry point used when attached to an already-running JVM. Classes the
     * host has already loaded are past the transformers, so this mode starts
     * the runtime with a reduced set of hooks.
     */
    public static void agentmain(final String options, final Instrumentation instrumentation) {
        // A dynamic attach carries no managed-launch token; it registers an independent USING claim before
        // runtime/plugin initialization, with its pre-handshake window recorded as the legacy boundary.
        if (!handshakeBeforeStart(options)) return;
        requestStart(
                StartupSuppressionInstaller.AttachmentMode.AGENTMAIN,
                options,
                instrumentation,
                JVM_SHUTDOWN_HOOK_REGISTRAR);
    }

    /**
     * Launch-lease handshake executed by both production entry points before runtime/plugin initialization.
     * The handshake class itself ships in the agent JAR, so this does not claim to run before every framework
     * byte; it runs before {@link #requestStart} begins installing hooks or starting the runtime. On failure the
     * framework is not started (fail closed) rather than loading files a concurrent helper may be replacing.
     *
     * @return true when startup/attach may proceed; false when it was rejected and must stop here
     */
    private static boolean handshakeBeforeStart(final String options) {
        try {
            final AgentOptions parsed = AgentOptions.parse(options, AgentOptions.defaultHome());
            dev.turboism.update.FrameworkUpdateHealth.confirmRuntimeUsing(parsed.home(), parsed.launchToken());
            return true;
        } catch (RuntimeException optionsFailure) {
            System.out.println("Turboism agent options rejected: " + optionsFailure.getMessage());
            return false;
        } catch (Throwable handshakeFailure) {
            FatalErrors.rethrowIfFatal(handshakeFailure);
            System.err.println(
                    "Turboism agent launch lease rejected; framework not started: " + handshakeFailure.getMessage());
            return false;
        }
    }

    static void requestStartForTesting(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final String rawOptions,
            final Instrumentation instrumentation,
            final ShutdownHookRegistrar shutdownHookRegistrar) {
        requestStart(attachmentMode, rawOptions, instrumentation, shutdownHookRegistrar);
    }

    static void requestStartForTesting(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final String rawOptions,
            final Instrumentation instrumentation,
            final ShutdownHookRegistrar shutdownHookRegistrar,
            final Consumer<Runnable> bootstrapThreadStarter) {
        requestStart(attachmentMode, rawOptions, instrumentation, shutdownHookRegistrar, bootstrapThreadStarter);
    }

    private static void requestStart(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final String rawOptions,
            final Instrumentation instrumentation,
            final ShutdownHookRegistrar shutdownHookRegistrar) {
        requestStart(
                attachmentMode,
                rawOptions,
                instrumentation,
                shutdownHookRegistrar,
                action -> BootstrapThreadFactory.create(action).start());
    }

    private static void requestStart(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final String rawOptions,
            final Instrumentation instrumentation,
            final ShutdownHookRegistrar shutdownHookRegistrar,
            final Consumer<Runnable> bootstrapThreadStarter) {
        final long timelineStartNanos = System.nanoTime();
        if (!START_REQUESTED.compareAndSet(false, true)) {
            RuntimeDiagnostics.debug("bootstrap", "Agent start ignored because the runtime was already requested");
            return;
        }
        try {
            final AgentOptions options;
            try {
                options = AgentOptions.parse(rawOptions, AgentOptions.defaultHome());
            } catch (RuntimeException exception) {
                START_REQUESTED.set(false);
                System.out.println("Turboism agent options rejected: " + exception.getMessage());
                return;
            }
            try {
                shutdownHookRegistrar.register(new Thread(TurboismAgent::shutdown, "turboism-shutdown"));
            } catch (RuntimeException failure) {
                START_REQUESTED.set(false);
                System.err.println("Turboism agent start rejected: shutdown hook is unavailable");
                return;
            }
            // Only a verified sole-Agent/attach-disabled premain can own definitions.
            // All installers and the bootstrap thread receive the same gateway; the
            // raw handle remains local to this entry segment. Ordinary/attach starts
            // retain their previous instrumentation and cannot admit lazy-edge leases.
            final Instrumentation hookInstrumentation =
                    attachmentMode == StartupSuppressionInstaller.AttachmentMode.PREMAIN && instrumentation != null
                            ? dev.turboism.adapter.cubism.optimization.triangulation.TriangulationDefinitionLifecycle
                                    .forPremain(instrumentation, TurboismAgent.class.getName())
                                    .instrumentation()
                            : instrumentation;
            final List<HookContributor> premainInstalled = new ArrayList<>();
            final List<HookContributor> contributors;
            final OptimizationPlan launchPlan;
            try (ArtifactJarSession ignoredArchiveSession = ArtifactJarSession.open()) {
                JvmShims.install(attachmentMode, hookInstrumentation, options);
                final dev.turboism.config.RuntimeStartupConfig loadedStartupPolicy = JvmShims.startupPolicy();
                final HookEnvironment premainEnvironment = HookEnvironment.builder()
                        .instrumentation(hookInstrumentation)
                        .attachmentMode(attachmentMode)
                        .options(options)
                        .classPath(System.getProperty("java.class.path", ""))
                        .workingDirectory(Path.of(System.getProperty("user.dir", ".")))
                        .startupPolicy(
                                loadedStartupPolicy != null
                                        ? loadedStartupPolicy
                                        : dev.turboism.config.RuntimeStartupConfig.load(options.home()))
                        .build();
                launchPlan = premainEnvironment.plan();
                final boolean premain = MeshMirrorHookContributor.premainOnly(attachmentMode);
                contributors = loadHookManifest();
                for (HookContributor contributor : contributors) {
                    if (contributor.phase() == HookContributor.Phase.PREMAIN) {
                        if (premain && installPhaseHook(contributor, premainEnvironment)) {
                            premainInstalled.add(contributor);
                        }
                    }
                }
            }
            bootstrapThreadStarter.accept(() -> start(
                    options,
                    hookInstrumentation,
                    attachmentMode,
                    List.copyOf(premainInstalled),
                    contributors,
                    launchPlan,
                    timelineStartNanos));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failStartSafely(failure);
        }
    }

    /**
     * Contains a synchronous start failure: reports it, rolls back the shim
     * transformers and premain hook handles the attempt already installed, and
     * releases {@code START_REQUESTED} so a later attach can retry from a clean
     * state. Nothing here may propagate into the host JVM: premain/agentmain
     * throwing would abort the host launch entirely.
     */
    private static void failStartSafely(final Throwable failure) {
        System.err.println(
                "Turboism agent start failed safely: " + failure.getClass().getName() + ": " + failure.getMessage());
        try {
            JvmShims.closeAll(TurboismAgent::runtimeWarn);
            HOOKS.get().closeAll(TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
        } catch (Throwable rollbackFailure) {
            FatalErrors.rethrowIfFatal(rollbackFailure);
            // Rollback is best-effort. Anything left installed is a bounded
            // single-target transformer or hook handle that stays until process
            // exit, matching the teardown rules of the runtime-start path.
        } finally {
            START_REQUESTED.set(false);
        }
    }

    private static void start(
            final AgentOptions options,
            final Instrumentation instrumentation,
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final List<HookContributor> premainInstalled,
            final List<HookContributor> contributors,
            final OptimizationPlan launchPlan,
            final long timelineStartNanos) {
        final List<HookContributor> bound = new ArrayList<>(premainInstalled);
        final VerifiedMeshMirrorHookInstaller meshMirrorHook = MeshMirrorHookContributor.CURRENT.get();
        final VerifiedWarpAltMirrorHookInstaller warpAltMirrorHook = WarpAltMirrorHookContributor.CURRENT.get();
        boolean published = false;
        final StartupLoadingWindow loading = StartupLoadingWindow.open();
        try {
            // Everything before this line installs the premain hooks, so the runtime's own phase
            // timer cannot see it; the window lifetime starts here.
            runtimeInfo("Turboism startup timeline: preRuntimeMs="
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos));
            RuntimeDiagnostics.debug("bootstrap", "Agent active; waiting for the Cubism host");
            final ResolvedHost resolved;
            final KernelRuntime runtime;
            // Share one open archive session across host resolution, host-bind attestation, and
            // runtime-started hooks so Cubism's JAR central directory and parsed metadata are reused.
            try (ArtifactJarSession ignoredArchiveSession = ArtifactJarSession.open()) {
                final Optional<ResolvedHost> located = KernelRuntimeLauncher.resolveHost(instrumentation, options);
                if (located.isEmpty()) {
                    loading.phase(StartupLoadingWindow.Phase.TIMED_OUT);
                    System.out.println("Turboism agent stopped: Cubism host class was not observed");
                    return;
                }
                loading.phase(StartupLoadingWindow.Phase.INITIALIZING);
                resolved = located.orElseThrow();
                runtimeInfo("Turboism startup timeline: hostObservedMs="
                        + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos));
                bound.addAll(installPhase(
                        contributors,
                        HookContributor.Phase.HOST_RESOLVED,
                        environment(instrumentation, attachmentMode, options, resolved, null, launchPlan)));
                runtime = KernelRuntimeLauncher.startKernelRuntime(
                        meshMirrorHook,
                        warpAltMirrorHook,
                        () -> KernelRuntimeLauncher.start(
                                options,
                                resolved,
                                prepared -> {
                                    final HookEnvironment runtimeEnvironment = environment(
                                            instrumentation, attachmentMode, options, resolved, prepared, launchPlan);
                                    prepareEarlyHooks(
                                            contributors,
                                            bound,
                                            contributor -> disableHookCapabilities(contributor, runtimeEnvironment),
                                            contributor -> {
                                                for (final String hookId : contributor.runtimeHookIds()) {
                                                    prepared.editorModelResolver()
                                                            .deferCapabilitiesRequiringHook(hookId);
                                                }
                                            },
                                            contributor -> bindRuntimeHook(contributor, runtimeEnvironment));
                                    installPhase(
                                            contributors, HookContributor.Phase.RUNTIME_STARTED, runtimeEnvironment);
                                    loading.phase(StartupLoadingWindow.Phase.PLUGINS);
                                },
                                prepared -> {
                                    loading.phase(StartupLoadingWindow.Phase.INTERFACE);
                                    final HookEnvironment runtimeEnvironment = environment(
                                            instrumentation, attachmentMode, options, resolved, prepared, launchPlan);
                                    for (HookContributor contributor : bound) {
                                        if (contributor.phase() == HookContributor.Phase.PREMAIN) {
                                            bindRuntimeHook(contributor, runtimeEnvironment);
                                        }
                                    }
                                }));
            }
            if (!RUNTIME.compareAndSet(null, runtime)) {
                loading.close();
                KernelRuntimeLauncher.closeDuplicateRuntimeAndHooks(runtime::close, meshMirrorHook, warpAltMirrorHook);
                return;
            }
            published = true;
            runtimeInfo("Turboism Developer Preview started: host=" + runtime.hostState()
                    + ", plugins=" + runtime.loadReport().loaded().size()
                    + ", failures=" + runtime.loadReport().failures().size());
        } catch (InterruptedException exception) {
            loading.phase(StartupLoadingWindow.Phase.FAILED);
            Thread.currentThread().interrupt();
            runtimeWarn("Turboism bootstrap interrupted");
        } catch (Throwable failure) {
            // @containment-exempt: loading phase set to failed before rethrowing fatal
            loading.phase(StartupLoadingWindow.Phase.FAILED);
            FatalErrors.rethrowIfFatal(failure);
            final KernelRuntime runtime = RUNTIME.get();
            if (runtime == null) {
                System.err.println("Turboism bootstrap failed safely: "
                        + failure.getClass().getName() + ": " + failure.getMessage());
                // Early failures have no runtime log owner, yet only the frames identify the fault.
                failure.printStackTrace(System.err);
                RuntimeDiagnostics.error("bootstrap", "Turboism bootstrap failed safely", failure);
            } else {
                runtime.error("bootstrap", "Turboism bootstrap failed safely", failure);
            }
        } finally {
            if (published) {
                runtimeInfo("Turboism startup timeline: loadingWindowClosedMs="
                        + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos));
                loading.close();
            }
            if (!published) {
                // Also covers host lookup timeout, identity/base-capability rejection,
                // and interruption before startKernelRuntime owns the later cleanup.
                HOOKS.get()
                        .closePhase(
                                HookContributor.Phase.RUNTIME_STARTED,
                                TurboismAgent::runtimeWarn,
                                TurboismAgent::runtimeInfo);
                HOOKS.get()
                        .closePhase(
                                HookContributor.Phase.HOST_RESOLVED,
                                TurboismAgent::runtimeWarn,
                                TurboismAgent::runtimeInfo);
                try {
                    KernelRuntimeLauncher.closePremainRuntimeHooks(meshMirrorHook, warpAltMirrorHook);
                } catch (Throwable cleanupFailure) {
                    FatalErrors.rethrowIfFatal(cleanupFailure);
                    runtimeWarn("Turboism premain runtime-hook cleanup failed safely: "
                            + cleanupFailure.getClass().getName());
                }
            }
        }
    }

    // The full manifest is required, including premain hooks that were not installed.
    // Consumers initialize after this pass, while successful premain hooks stay pending
    // until their plugin-dependent bridge binds in the after-plugins callback.
    static void prepareEarlyHooks(
            final List<HookContributor> contributors,
            final List<HookContributor> installed,
            final java.util.function.Consumer<HookContributor> unavailable,
            final java.util.function.Consumer<HookContributor> pending,
            final java.util.function.Consumer<HookContributor> bind) {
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
    private record BoundHook(
            HookContributor contributor, List<VerifiedInstall<?>> deferred, List<Runnable> afterWeave) {}

    private static List<HookContributor> installPhase(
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
        final Map<HookContributor, BoundHook> bound = bindPhaseHooks(ordered, environment);
        final List<HookContributor> installed = weavePhaseHooks(ordered, bound, environment);
        // Hook installation runs before the runtime exists, so its cost is invisible to the
        // runtime's phase timer even though every launch pays it.
        runtimeInfo("Turboism hook phase " + phase + " completed: installed=" + installed.size() + " of "
                + contributors.size() + " elapsedMs="
                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - phaseStartedAt));
        return installed;
    }

    /**
     * Weaves deferred hooks of one phase in declaration order, combining their retransformations
     * into one JVM safepoint when multiple hooks share the same instrumentation.
     */
    private static List<HookContributor> weavePhaseHooks(
            final List<HookContributor> ordered,
            final Map<HookContributor, BoundHook> bound,
            final HookEnvironment environment) {
        final List<BoundHook> deferredOrder = new ArrayList<>();
        for (HookContributor contributor : ordered) {
            final BoundHook pending = bound.get(contributor);
            if (pending != null && !pending.deferred().isEmpty()) {
                deferredOrder.add(pending);
            }
        }
        if (deferredOrder.size() <= 1 || !canBatchRetransform(deferredOrder)) {
            final List<HookContributor> installed = new ArrayList<>();
            for (HookContributor contributor : ordered) {
                final BoundHook pending = bound.get(contributor);
                if (pending != null && weaveBoundHook(pending, environment)) {
                    installed.add(contributor);
                }
            }
            return installed;
        }
        final Instrumentation sharedInstrumentation =
                deferredOrder.get(0).deferred().get(0).context().instrumentation();
        final List<BoundHook> preparedHooks = new ArrayList<>(deferredOrder.size());
        final Set<Class<?>> batchTargets = new LinkedHashSet<>();
        for (BoundHook pending : deferredOrder) {
            if (prepareBoundHook(pending, environment, batchTargets)) {
                preparedHooks.add(pending);
            }
        }
        boolean batchSucceeded = true;
        if (!batchTargets.isEmpty()) {
            try {
                sharedInstrumentation.retransformClasses(batchTargets.toArray(Class<?>[]::new));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                batchSucceeded = false;
                runtimeWarn("Turboism batched retransform fell back to per-hook weaving: "
                        + failure.getClass().getSimpleName());
            }
        }
        final Set<HookContributor> wovenDeferred = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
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
                for (VerifiedInstall<?> hook : pending.deferred()) {
                    try {
                        hook.resetAfterBatchRollback();
                    } catch (Throwable cleanup) {
                        FatalErrors.rethrowIfFatal(cleanup);
                    }
                }
            }
            for (BoundHook pending : preparedHooks) {
                if (weaveBoundHook(pending, environment)) {
                    wovenDeferred.add(pending.contributor());
                }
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

    private static boolean canBatchRetransform(final List<BoundHook> deferredOrder) {
        Instrumentation shared = null;
        for (BoundHook pending : deferredOrder) {
            for (VerifiedInstall<?> hook : pending.deferred()) {
                final Instrumentation candidate = hook.context().instrumentation();
                if (candidate == null) {
                    return false;
                }
                if (shared == null) {
                    shared = candidate;
                } else if (shared != candidate) {
                    return false;
                }
            }
        }
        return shared != null && shared.isRetransformClassesSupported();
    }

    private static boolean prepareBoundHook(
            final BoundHook pending, final HookEnvironment environment, final Set<Class<?>> batchTargets) {
        try {
            for (VerifiedInstall<?> hook : pending.deferred()) {
                batchTargets.addAll(hook.prepareAndRegister());
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    "Turboism hook disabled safely: " + pending.contributor().id(),
                    failure);
            disableHookCapabilities(pending.contributor(), environment);
            HOOKS.get().closeHook(pending.contributor().id(), TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
            return false;
        }
    }

    private static boolean finishBoundHook(final BoundHook pending, final HookEnvironment environment) {
        try {
            for (VerifiedInstall<?> hook : pending.deferred()) {
                hook.finishAfterRetransform();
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
            HOOKS.get().closeHook(pending.contributor().id(), TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
            return false;
        }
    }

    /**
     * Binds every hook of one phase. Contributors that defer their weave bind concurrently, because
     * bridge construction is independent per hook; the rest install inline exactly as before.
     */
    private static Map<HookContributor, BoundHook> bindPhaseHooks(
            final List<HookContributor> ordered, final HookEnvironment environment) {
        final Map<HookContributor, BoundHook> bound = new IdentityHashMap<>();
        final List<HookContributor> parallel = new ArrayList<>();
        for (HookContributor contributor : ordered) {
            if (contributor.defersWeave()) {
                parallel.add(contributor);
            }
        }
        if (parallel.size() > 1) {
            bindConcurrently(parallel, environment, bound);
        } else {
            for (HookContributor contributor : parallel) {
                bindHook(contributor, environment, bound, null);
            }
        }
        for (HookContributor contributor : ordered) {
            if (!contributor.defersWeave()) {
                bindHook(contributor, environment, bound, null);
            }
        }
        return bound;
    }

    private static void bindConcurrently(
            final List<HookContributor> contributors,
            final HookEnvironment environment,
            final Map<HookContributor, BoundHook> bound) {
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final ExecutorService pool = dev.turboism.runtime.exec.RuntimeThreads.fixedLane(
                Math.min(PARALLEL_BIND_THREADS, contributors.size()),
                contributors.size(),
                dev.turboism.runtime.exec.RuntimeThreads.daemonThreads(
                        "turboism-hook-bind",
                        dev.turboism.runtime.exec.RuntimeThreads.contextClassLoader(TurboismAgent.class)));
        try {
            for (HookContributor contributor : contributors) {
                pool.execute(() -> {
                    try (WeaveDeferral.Batch batch = WeaveDeferral.begin();
                            ArtifactJarSession ignoredSession = ArtifactJarSession.join(parentScope)) {
                        bindHook(contributor, environment, bound, batch);
                    } catch (Throwable failure) {
                        // The weave stage reports the failure through the hook's own protocol; a
                        // failed bind leaves the hook uninstalled, never half-registered.
                        FatalErrors.rethrowIfFatal(failure);
                        RuntimeDiagnostics.warn("bootstrap", "Turboism hook bind failed safely: " + contributor.id());
                    }
                });
            }
        } finally {
            pool.shutdown();
            try {
                if (!pool.awaitTermination(PARALLEL_BIND_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                    pool.shutdownNow();
                }
            } catch (InterruptedException interrupted) {
                pool.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void bindHook(
            final HookContributor contributor,
            final HookEnvironment environment,
            final Map<HookContributor, BoundHook> bound,
            final WeaveDeferral.Batch batch) {
        if (!installPhaseHook(contributor, environment)) {
            return;
        }
        synchronized (bound) {
            bound.put(
                    contributor,
                    new BoundHook(
                            contributor,
                            batch == null ? List.of() : batch.hooks(),
                            batch == null ? List.of() : batch.afterWeave()));
        }
    }

    /**
     * Installs one hook on the calling thread. The weave runs inline unless the calling thread opened
     * a {@link WeaveDeferral.Batch}; a batch is what lets the phase bind every verified hook before
     * any retransformation runs.
     */
    private static boolean installPhaseHook(final HookContributor contributor, final HookEnvironment environment) {
        boolean installed = false;
        try {
            final String refusal = startupPolicyRefusal(contributor, environment);
            if (refusal != null) {
                runtimeWarn("Turboism hook disabled by startup policy: " + contributor.id() + " (" + refusal + ")");
                return false;
            }
            if (!contributor.admitted(environment)) {
                return false;
            }
            final long installStartedAt = System.nanoTime();
            HookInstallCostProbe.begin();
            final AutoCloseable handle = contributor.install(environment.forHook(contributor.id()));
            final long installMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - installStartedAt);
            final String installCost = HookInstallCostProbe.report();
            if (installMillis >= SLOW_HOOK_INSTALL_MILLIS) {
                runtimeInfo("Turboism slow hook install: id=" + contributor.id() + " phase=" + contributor.phase()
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
            HOOKS.get().enroll(contributor, () -> {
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
     * Runs the weaves a binding pass deferred, in hook order. A failed weave withdraws the hook the
     * same way an inline installation failure does.
     */
    private static boolean weaveBoundHook(final BoundHook pending, final HookEnvironment environment) {
        if (pending.deferred().isEmpty()) {
            return true;
        }
        try {
            for (VerifiedInstall<?> hook : pending.deferred()) {
                hook.weave();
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
            HOOKS.get().closeHook(pending.contributor().id(), TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
            return false;
        }
    }

    /**
     * Central startup-policy gate applied to every hook before {@code admitted}
     * runs: the operator's {@code hooks.disabledIds} kill switch always wins,
     * and safe mode skips every contributor that is not marked
     * {@link HookContributor#requiredInSafeMode()}. A {@code null} policy (a
     * test environment without the suppression shim) only honours the
     * environment's own safe-mode flag.
     *
     * @return a short refusal reason, or {@code null} when installation may proceed
     */
    static String startupPolicyRefusal(final HookContributor contributor, final HookEnvironment environment) {
        final dev.turboism.config.RuntimeStartupConfig policy = environment.startupPolicy();
        if (policy != null && policy.disabledHookIds().contains(contributor.policyId())) {
            return "hooks.disabledIds contains " + contributor.policyId();
        }
        final boolean safeMode = environment.safeMode() || (policy != null && policy.safeMode());
        if (safeMode && !contributor.requiredInSafeMode()) {
            return "safe mode";
        }
        return null;
    }

    static boolean meshInterpolationEnabled(
            final dev.turboism.config.RuntimeStartupConfig policy, final boolean requested) {
        return requested
                && policy != null
                && policy.hookEnabled(MeshInterpolationHookContributor.INTERPOLATION_POLICY_ID);
    }

    static boolean meshInterpolationRequested(final String option) {
        return Boolean.parseBoolean(option);
    }

    static boolean modelSerializationEnabled(
            final dev.turboism.config.RuntimeStartupConfig policy, final boolean requested) {
        return requested
                && policy != null
                && policy.hookEnabled(MeshInterpolationHookContributor.SERIALIZATION_POLICY_ID);
    }

    static boolean shaderUniformEnabled(
            final dev.turboism.config.RuntimeStartupConfig policy, final boolean requested) {
        return requested && policy != null && policy.hookEnabled(ShaderUniformHookContributor.HOOK_POLICY_ID);
    }

    static boolean shaderUniformRequested(final String option) {
        return Boolean.parseBoolean(option);
    }

    private static void disableHookCapabilities(final HookContributor contributor, final HookEnvironment environment) {
        environment.runtime().ifPresent(runtime -> {
            for (final String hookId : contributor.runtimeHookIds()) {
                runtime.disableEditorCapabilitiesRequiringHook(hookId);
            }
        });
    }

    private static void bindRuntimeHook(final HookContributor contributor, final HookEnvironment environment) {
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
            HOOKS.get().closeHook(contributor.id(), TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
            runtimeWarn("Turboism hook binding disabled safely: " + contributor.id());
        }
    }

    private static HookEnvironment environment(
            final Instrumentation instrumentation,
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final AgentOptions options,
            final ResolvedHost resolved,
            final KernelRuntime runtime,
            final OptimizationPlan launchPlan) {
        return HookEnvironment.builder()
                .instrumentation(instrumentation)
                .attachmentMode(attachmentMode)
                .options(options)
                .host(resolved.host())
                .runtime(runtime)
                .profile(resolved.profile())
                .hostResolution(resolved.resolution())
                .fullRuntimeAdmission(resolved.fullRuntimeAdmission())
                .safeMode(JvmShims.safeModeActive())
                .startupPolicy(JvmShims.startupPolicy())
                .verificationDirectory(options.home().resolve("state").resolve("verification"))
                .plan(launchPlan)
                .build();
    }

    private static List<HookContributor> loadHookManifest() {
        try {
            return HookManifest.load(TurboismAgent.class.getClassLoader());
        } catch (HookManifest.HookManifestException failure) {
            RuntimeDiagnostics.warn("bootstrap", "Turboism hooks disabled safely: " + failure.getMessage());
            return List.of();
        }
    }

    private static void runtimeInfo(final String message) {
        final KernelRuntime runtime = RUNTIME.get();
        if (runtime == null) {
            RuntimeDiagnostics.info("bootstrap", message);
        } else {
            runtime.info("bootstrap", message);
        }
    }

    private static void runtimeWarn(final String message) {
        final KernelRuntime runtime = RUNTIME.get();
        if (runtime == null) {
            RuntimeDiagnostics.warn("bootstrap", message);
        } else {
            runtime.warn("bootstrap", message);
        }
    }

    private static void shutdown() {
        final KernelRuntime runtime = RUNTIME.getAndSet(null);
        HOOKS.get().closeOnProcessExit(TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
        if (runtime == null) {
            return;
        }
        try {
            runtime.closeForProcessExit();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            System.err.println("Turboism process-exit report cleanup failed safely: RUNTIME_CLOSE_FAILED");
        }
    }

    static boolean shutdownForTesting() {
        JvmShims.closeAll(TurboismAgent::runtimeWarn);
        HOOKS.get().closeAll(TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
        final KernelRuntime runtime = RUNTIME.getAndSet(null);
        if (runtime == null) {
            return false;
        }
        try {
            runtime.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error("bootstrap", "Shutdown hook failed safely: RUNTIME_CLOSE_FAILED", failure);
        }
        return true;
    }
}
