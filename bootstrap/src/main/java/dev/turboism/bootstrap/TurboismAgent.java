package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline;
import dev.turboism.bootstrap.KernelRuntimeLauncher.ResolvedHost;
import dev.turboism.bootstrap.startup.StartupLoadingWindow;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Java-agent entrypoint for the Turboism 0.1 Developer Preview.
 *
 * <p>This class owns the agent lifecycle only: both entry points, the launch-lease handshake, the
 * {@link HookEnvironment} of each phase, start and failure containment, and shutdown. Hook phase
 * scheduling lives in {@link HookInstallPipeline}. Install-time hooks are no longer wired here: the
 * agent scans the {@code META-INF/turboism/hooks} manifest, and verified/fail-closed semantics live
 * in the contributors and their installers.</p>
 */
public final class TurboismAgent {

    private static final String SYSTEM_PROXIES_PROPERTY = "java.net.useSystemProxies";
    private static final String SYSTEM_PROXIES_ENABLED = "true";
    private static final AtomicBoolean START_REQUESTED = new AtomicBoolean(false);
    private static final AtomicReference<KernelRuntime> RUNTIME = new AtomicReference<>();
    private static final AtomicReference<HookRegistry> HOOKS = new AtomicReference<>(new HookRegistry());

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
     *
     * @param options the options
     * @param instrumentation the instrumentation
     */
    public static void premain(final String options, final Instrumentation instrumentation) {
        enableSystemProxiesByDefault();
        if (!handshakeBeforeStart(options)) return;
        requestStart(
                StartupSuppressionInstaller.AttachmentMode.PREMAIN,
                options,
                instrumentation,
                JVM_SHUTDOWN_HOOK_REGISTRAR);
    }

    /** Enables OS system proxy resolution unless explicitly configured on the JVM command line. */
    static void enableSystemProxiesByDefault() {
        if (System.getProperty(SYSTEM_PROXIES_PROPERTY) == null) {
            System.setProperty(SYSTEM_PROXIES_PROPERTY, SYSTEM_PROXIES_ENABLED);
        }
    }

    /**
     * Entry point used when attached to an already-running JVM. Classes the
     * host has already loaded are past the transformers, so this mode starts
     * the runtime with a reduced set of hooks.
     *
     * @param options the options
     * @param instrumentation the instrumentation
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
        HostSlotRegistry.ensureCellResolverPublished();
        if (!START_REQUESTED.compareAndSet(false, true)) {
            RuntimeDiagnostics.debug("bootstrap", "Agent start ignored because the runtime was already requested");
            return;
        }
        ArtifactJarSession.Handoff archiveHandoff = null;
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
            final String classPath = System.getProperty("java.class.path", "");
            final Path workingDirectory = Path.of(System.getProperty("user.dir", "."));
            final StartupSuppressionInstaller.HostArtifactContext premainHostContext =
                    StartupSuppressionInstaller.HostArtifactContext.of(classPath, workingDirectory);
            final List<HookContributor> premainInstalled = new ArrayList<>();
            final HookManifest.Parsed parsedManifest;
            final List<HookContributor> premainContributors;
            final OptimizationPlan launchPlan;
            final ArtifactJarSession premainArchiveSession = ArtifactJarSession.open();
            try {
                final LoadedClassSnapshot premainSnapshot = new LoadedClassSnapshot(hookInstrumentation);
                HookEnvironment premainEnvironment = null;
                try {
                    JvmShims.install(attachmentMode, hookInstrumentation, options, premainSnapshot, premainHostContext);
                    final dev.turboism.config.RuntimeStartupConfig loadedStartupPolicy = JvmShims.startupPolicy();
                    premainEnvironment = HookEnvironment.builder()
                            .instrumentation(hookInstrumentation)
                            .attachmentMode(attachmentMode)
                            .options(options)
                            .classPath(classPath)
                            .workingDirectory(workingDirectory)
                            .hostArtifactContext(premainHostContext)
                            .startupPolicy(
                                    loadedStartupPolicy != null
                                            ? loadedStartupPolicy.withSafeModeOverride(options.safeMode())
                                            : dev.turboism.config.RuntimeStartupConfig.load(options.home())
                                                    .withSafeModeOverride(options.safeMode()))
                            .loadedClasses(premainSnapshot)
                            .build();
                    launchPlan = premainEnvironment.plan();
                    final boolean premain = attachmentMode == StartupSuppressionInstaller.AttachmentMode.PREMAIN;
                    final HookInstallPipeline pipeline = hookPipeline();
                    final HookManifest.Parsed parsed = parseHookManifest();
                    final List<HookContributor> loadedPremain = parsed != null ? loadPremainHooks(parsed) : null;
                    parsedManifest = loadedPremain != null ? parsed : null;
                    premainContributors = loadedPremain != null ? loadedPremain : List.of();
                    for (HookContributor contributor : premainContributors) {
                        if (premain && pipeline.installPhaseHook(contributor, premainEnvironment)) {
                            premainInstalled.add(contributor);
                        }
                    }
                } finally {
                    if (premainEnvironment != null) {
                        premainEnvironment.endPhase();
                    } else {
                        premainHostContext.clear();
                        premainSnapshot.endPhase();
                    }
                }
                archiveHandoff = premainArchiveSession.detachForHandoff();
            } finally {
                premainArchiveSession.close();
            }
            final ArtifactJarSession.Handoff handoff = archiveHandoff;
            bootstrapThreadStarter.accept(() -> start(
                    options,
                    hookInstrumentation,
                    attachmentMode,
                    List.copyOf(premainInstalled),
                    parsedManifest,
                    premainContributors,
                    handoff,
                    launchPlan,
                    timelineStartNanos));
            archiveHandoff = null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeHandoffSafely(archiveHandoff);
            archiveHandoff = null;
            failStartSafely(failure);
        } finally {
            closeHandoffSafely(archiveHandoff);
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

    /**
     * Composes the hook pipeline over this agent's handle registry and log routing.
     *
     * @return a pipeline that enrolls into the registry the process currently owns
     */
    private static HookInstallPipeline hookPipeline() {
        return HookInstallPipeline.create(
                () -> HOOKS.get(),
                TurboismAgent::runtimeInfo,
                TurboismAgent::runtimeWarn,
                WeaveRetransform.instrumentation());
    }

    private static void start(
            final AgentOptions options,
            final Instrumentation instrumentation,
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final List<HookContributor> premainInstalled,
            final HookManifest.Parsed parsedManifest,
            final List<HookContributor> premainContributors,
            final ArtifactJarSession.Handoff archiveHandoff,
            final OptimizationPlan launchPlan,
            final long timelineStartNanos) {
        // Claim the archive session opened in premain so Cubism's open JarFile and ZIP central
        // directory persist across host resolution, host-bind attestation, and runtime-started
        // hooks, and always close deterministically on completion, timeout, or failure.
        try (ArtifactJarSession ignoredArchiveSession =
                archiveHandoff != null ? archiveHandoff.claim() : ArtifactJarSession.open()) {
            final HookInstallPipeline pipeline = hookPipeline();
            final List<HookContributor> bound = new ArrayList<>(premainInstalled);
            final AutoCloseable meshMirrorHook = PremainMirrorHookSlots.MESH_MIRROR.get();
            final AutoCloseable warpAltMirrorHook = PremainMirrorHookSlots.WARP_ALT_MIRROR.get();
            boolean published = false;
            final PerformanceProbeStartupTimeline startupTimeline =
                    options.performanceProbeInstall() ? new PerformanceProbeStartupTimeline(timelineStartNanos) : null;
            final StartupLoadingWindow loading = StartupLoadingWindow.open();
            try {
                // Everything before this line installs the premain hooks, so the runtime's own phase
                // timer cannot see it; the window lifetime starts here.
                final long preRuntimeMs = startupTimeline != null
                        ? startupTimeline.recordPreRuntime()
                        : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos);
                runtimeInfo("Turboism startup timeline: preRuntimeMs=" + preRuntimeMs);
                RuntimeDiagnostics.debug("bootstrap", "Agent active; waiting for the Cubism host");
                final ResolvedHost resolved;
                final KernelRuntime runtime;
                final Optional<ResolvedHost> located = KernelRuntimeLauncher.resolveHost(instrumentation, options);
                if (located.isEmpty()) {
                    loading.phase(StartupLoadingWindow.Phase.TIMED_OUT);
                    System.out.println("Turboism agent stopped: Cubism host class was not observed");
                    return;
                }
                loading.phase(StartupLoadingWindow.Phase.INITIALIZING);
                resolved = located.orElseThrow();
                final long hostObservedMs = startupTimeline != null
                        ? startupTimeline.recordHostObserved()
                        : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos);
                runtimeInfo("Turboism startup timeline: hostObservedMs=" + hostObservedMs);
                final List<HookContributor> contributors =
                        loadRemainingHooks(parsedManifest, premainContributors, bound);
                bound.addAll(pipeline.installPhase(
                        contributors,
                        HookContributor.Phase.HOST_RESOLVED,
                        environment(
                                instrumentation,
                                attachmentMode,
                                options,
                                resolved,
                                null,
                                launchPlan,
                                startupTimeline)));
                runtime = KernelRuntimeLauncher.startKernelRuntime(
                        meshMirrorHook,
                        warpAltMirrorHook,
                        () -> KernelRuntimeLauncher.start(
                                options,
                                resolved,
                                prepared -> {
                                    final HookEnvironment runtimeEnvironment = environment(
                                            instrumentation,
                                            attachmentMode,
                                            options,
                                            resolved,
                                            prepared,
                                            launchPlan,
                                            startupTimeline);
                                    pipeline.beforePlugins(contributors, bound, runtimeEnvironment);
                                    loading.phase(StartupLoadingWindow.Phase.PLUGINS);
                                },
                                prepared -> {
                                    loading.phase(StartupLoadingWindow.Phase.INTERFACE);
                                    pipeline.afterPlugins(
                                            bound,
                                            environment(
                                                    instrumentation,
                                                    attachmentMode,
                                                    options,
                                                    resolved,
                                                    prepared,
                                                    launchPlan,
                                                    startupTimeline));
                                }));
                if (!RUNTIME.compareAndSet(null, runtime)) {
                    loading.close();
                    KernelRuntimeLauncher.closeDuplicateRuntimeAndHooks(
                            runtime::close, meshMirrorHook, warpAltMirrorHook);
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
                    final long loadingWindowClosedMs = startupTimeline != null
                            ? startupTimeline.recordLoadingWindowClosed()
                            : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - timelineStartNanos);
                    runtimeInfo("Turboism startup timeline: loadingWindowClosedMs=" + loadingWindowClosedMs);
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
        } catch (java.io.IOException closeFailure) {
            runtimeWarn("Turboism archive session cleanup failed safely: "
                    + closeFailure.getClass().getName());
        }
    }

    private static HookEnvironment environment(
            final Instrumentation instrumentation,
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final AgentOptions options,
            final ResolvedHost resolved,
            final KernelRuntime runtime,
            final OptimizationPlan launchPlan,
            final PerformanceProbeStartupTimeline startupTimeline) {
        final dev.turboism.config.RuntimeStartupConfig startupPolicy = JvmShims.startupPolicy();
        return HookEnvironment.builder()
                .instrumentation(instrumentation)
                .attachmentMode(attachmentMode)
                .options(options)
                .host(resolved.host())
                .runtime(runtime)
                .profile(resolved.profile())
                .hostResolution(resolved.resolution())
                .fullRuntimeAdmission(resolved.fullRuntimeAdmission())
                .safeMode(JvmShims.safeModeActive() || options.safeMode())
                .startupPolicy(startupPolicy != null ? startupPolicy.withSafeModeOverride(options.safeMode()) : null)
                .verificationDirectory(options.home().resolve("state").resolve("verification"))
                .plan(launchPlan)
                .startupTimeline(startupTimeline)
                .build();
    }

    private static void closeHandoffSafely(final ArtifactJarSession.Handoff handoff) {
        if (handoff == null) {
            return;
        }
        try {
            handoff.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn("bootstrap", "Turboism archive session handoff cleanup failed safely");
        }
    }

    private static HookManifest.Parsed parseHookManifest() {
        try {
            return HookManifest.parse(TurboismAgent.class.getClassLoader());
        } catch (HookManifest.HookManifestException failure) {
            RuntimeDiagnostics.warn("bootstrap", "Turboism hooks disabled safely: " + failure.getMessage());
            return null;
        }
    }

    private static List<HookContributor> loadPremainHooks(final HookManifest.Parsed parsedManifest) {
        try {
            return parsedManifest.loadPremain(TurboismAgent.class.getClassLoader());
        } catch (HookManifest.HookManifestException failure) {
            RuntimeDiagnostics.warn("bootstrap", "Turboism hooks disabled safely: " + failure.getMessage());
            return null;
        }
    }

    private static List<HookContributor> loadRemainingHooks(
            final HookManifest.Parsed parsedManifest,
            final List<HookContributor> premainContributors,
            final List<HookContributor> bound) {
        if (parsedManifest == null) {
            return List.of();
        }
        try {
            return parsedManifest.loadAll(TurboismAgent.class.getClassLoader(), premainContributors);
        } catch (HookManifest.HookManifestException failure) {
            runtimeWarn("Turboism hooks disabled safely: " + failure.getMessage());
            HOOKS.get()
                    .closePhase(HookContributor.Phase.PREMAIN, TurboismAgent::runtimeWarn, TurboismAgent::runtimeInfo);
            bound.clear();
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

    /**
     * Root-package lifecycle holder SPI for runtime-dependent premain mirror hooks so the agent and
     * runtime launcher can snapshot and close active premain handles without depending on
     * {@code dev.turboism.bootstrap.installer}.
     */
    public static final class PremainMirrorHookSlots {

        /** Active premain mesh-mirror hook handle. */
        public static final AtomicReference<AutoCloseable> MESH_MIRROR = new AtomicReference<>();

        /** Active premain warp-alt-mirror hook handle. */
        public static final AtomicReference<AutoCloseable> WARP_ALT_MIRROR = new AtomicReference<>();

        private PremainMirrorHookSlots() {}

        /**
         * Closes {@code candidate} if it is still the active handle in {@code slot}.
         *
         * @param slot the lifecycle holder slot
         * @param candidate the snapshotted handle to close when still current
         * @throws Exception if closing the handle fails
         */
        public static void closeCurrent(final AtomicReference<AutoCloseable> slot, final AutoCloseable candidate)
                throws Exception {
            if (candidate == null || !slot.compareAndSet(candidate, null)) {
                return;
            }
            candidate.close();
        }
    }
}
