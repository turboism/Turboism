package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.performance.NativePerformanceProbeBridge;
import dev.turboism.adapter.cubism.performance.PerformanceProbeMethodTransformer;
import dev.turboism.adapter.cubism.performance.PerformanceProbeMetric;
import dev.turboism.adapter.cubism.performance.PerformanceProbeRecorder;
import dev.turboism.adapter.cubism.performance.PerformanceProbeReportWriter;
import dev.turboism.adapter.cubism.performance.PerformanceProbeRollbackWriter;
import dev.turboism.adapter.cubism.performance.PerformanceProbeSessionMonitor;
import dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline;
import dev.turboism.adapter.cubism.performance.PerformanceProbeTargets;
import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.carrier.PerformanceProbeCallback;
import dev.turboism.bootstrap.carrier.PerformanceProbeCarrier;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

/** Owns an exact-version Cubism 5.3 validation-only timing transformer. */
public final class VerifiedPerformanceProbeInstaller implements AutoCloseable {

    private static final Duration ADMISSION_TIMEOUT = Duration.ofSeconds(120);

    /** Reviewed table that declares the admitted generations, their kernels and owners. */
    private static final String PROBE_TABLE = "performance-probe";

    /** Table flag stating the timing probe instruments the generation at all. */
    private static final String PROBE_SUPPORTED_FLAG = "probeSupported";

    /** Scenario name admitting the opt-in image-pipeline diagnostics. */
    private static final String IMAGE_SCENARIO = "images";

    /** Scenario name admitting the render timing subset. */
    private static final String CAMERA_SCENARIO = "camera";

    /** Scenario name admitting the render and edit timing subset. */
    private static final String EDIT_SCENARIO = "edit";

    /** Scenario name admitting runtime peak memory, OOM, and EDT freeze telemetry. */
    private static final String MEMORY_SCENARIO = "memory";

    /** Scenario name admitting core workflow latency and runtime peak memory telemetry. */
    private static final String WORKFLOWS_SCENARIO = "workflows";

    /** Scenario name admitting structured host startup timeline telemetry. */
    private static final String STARTUP_SCENARIO = "startup";

    /** Reviewed generations as the table declares them, oldest first. */
    private static final Set<String> PROBE_GENERATIONS =
            TargetClassTable.load(PROBE_TABLE).keySet();

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String cubismVersion;
    private final String artifactSha256;
    private final List<PerformanceProbeMethodTransformer.Target> targets;
    private final PerformanceProbeMethodTransformer transformer;
    private final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
    private final PerformanceProbeCallback callback = new PerformanceProbeCallback() {
        @Override
        public long enter(final int metricId) {
            return NativePerformanceProbeBridge.enter(recorder, metricId);
        }

        @Override
        public void exit(final int metricId, final long startedNanos) {
            NativePerformanceProbeBridge.exit(recorder, metricId, startedNanos);
        }
    };
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean admitted = new AtomicBoolean();
    private final List<Class<?>> transformed = new ArrayList<>();
    private final LoadedClassIndex loadedClasses;
    private final PerformanceProbeStartupTimeline startupTimeline;
    private final ScheduledExecutorService reporter = Executors.newSingleThreadScheduledExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "turboism-performance-probe");
        thread.setDaemon(true);
        return thread;
    });
    private volatile String runId;
    private volatile Path rollbackOutput;
    private volatile String variant;
    private volatile String scenario;
    private volatile PerformanceProbeSessionMonitor sessionMonitor;
    private volatile WatchService triggerWatchService;

    /**
     * Creates a new {@code VerifiedPerformanceProbeInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param carrierJar the carrierJar
     * @param scenario the scenario
     * @throws Exception if the operation fails
     */
    public VerifiedPerformanceProbeInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final Path carrierJar,
            final String scenario)
            throws Exception {
        this(instrumentation, hostArtifact, hostClassLoader, carrierJar, scenario, java.util.Optional.empty(), null);
    }

    /**
     * Compatibility-aware variant: when the artifact digest is unreviewed, the
     * probe profile is keyed by the declared generation the host bound to.
     *
     * @param admittedGeneration the generation bound to the declared version,
     *     empty unless the host is declared-generation-bound
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param carrierJar the carrierJar
     * @param scenario the scenario
     * @throws Exception if the operation fails
     */
    public VerifiedPerformanceProbeInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final Path carrierJar,
            final String scenario,
            final java.util.Optional<String> admittedGeneration)
            throws Exception {
        this(instrumentation, hostArtifact, hostClassLoader, carrierJar, scenario, admittedGeneration, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param carrierJar the carrierJar
     * @param scenario the scenario
     * @param admittedGeneration the admittedGeneration
     * @throws Exception if the operation fails
     */
    public VerifiedPerformanceProbeInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final Path carrierJar,
            final String scenario,
            final java.util.Optional<String> admittedGeneration,
            final LoadedClassIndex loadedClasses)
            throws Exception {
        this(
                instrumentation,
                hostArtifact,
                hostClassLoader,
                carrierJar,
                scenario,
                admittedGeneration,
                loadedClasses,
                null);
    }

    /**
     * @param loadedClasses   the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param startupTimeline optional host startup timeline recorder for schema v3 reports
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param carrierJar the carrierJar
     * @param scenario the scenario
     * @param admittedGeneration the admittedGeneration
     * @throws Exception if the operation fails
     */
    public VerifiedPerformanceProbeInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final Path carrierJar,
            final String scenario,
            final java.util.Optional<String> admittedGeneration,
            final LoadedClassIndex loadedClasses,
            final PerformanceProbeStartupTimeline startupTimeline)
            throws Exception {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.loadedClasses = loadedClasses;
        this.startupTimeline = startupTimeline;
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(hostArtifact);
        final ProbeProfile profile = profileForArtifact(digest, scenario, admittedGeneration);
        this.cubismVersion = profile.cubismVersion();
        this.artifactSha256 = digest.sha256();
        this.targets = profile.targets();
        appendCarrier(Objects.requireNonNull(carrierJar, "carrierJar"));
        final Class<?> visibleCarrier =
                HostClassCache.load(hostClassLoader, PerformanceProbeCarrier.class.getName(), false);
        if (visibleCarrier != PerformanceProbeCarrier.class
                || visibleCarrier.getClassLoader() != ClassLoader.getSystemClassLoader()) {
            throw new IllegalStateException("performance probe carrier identity mismatch");
        }
        this.transformer = new PerformanceProbeMethodTransformer(hostClassLoader, hostArtifact, targets);
    }

    /**
     * Executes {@code profileForArtifact}.
     *
     * @param artifact the artifact
     * @return the result
     */
    public static ProbeProfile profileForArtifact(final HostArtifactDigest artifact) {
        return profileForArtifact(artifact, "camera");
    }

    /**
     * Executes {@code profileForArtifact}.
     *
     * @param artifact the artifact
     * @param scenario the scenario
     * @return the result
     */
    public static ProbeProfile profileForArtifact(final HostArtifactDigest artifact, final String scenario) {
        return profileForArtifact(artifact, scenario, java.util.Optional.empty());
    }

    /**
     * Executes {@code profileForArtifact}.
     *
     * @param artifact the artifact
     * @param scenario the scenario
     * @param admittedGeneration the admittedGeneration
     * @return the result
     */
    public static ProbeProfile profileForArtifact(
            final HostArtifactDigest artifact,
            final String scenario,
            final java.util.Optional<String> admittedGeneration) {
        Objects.requireNonNull(artifact, "artifact");
        try {
            return profileForDigest(artifact, scenario);
        } catch (IllegalArgumentException unreviewed) {
            if (admittedGeneration.isPresent()) {
                return profileForVersion(admittedGeneration.orElseThrow(), scenario);
            }
            throw unreviewed;
        }
    }

    private static ProbeProfile profileForDigest(final HostArtifactDigest artifact, final String scenario) {
        final java.util.Optional<String> version = ReviewedHostArtifacts.cubismVersionOf(artifact);
        if (version.isEmpty()) {
            throw new IllegalArgumentException("unsupported Cubism artifact for performance probe");
        }
        return profileForVersion(version.orElseThrow(), scenario);
    }

    /**
     * Probe profile keyed by the declared reviewed generation a compatibility
     * host bound to, instead of the artifact digest.
     *
     * <p>The target families split where the reviewed jars split, so the
     * {@code performance-probe} table states both the admission and the kernel of every
     * generation. A newly reviewed patch therefore declares its own row instead of
     * inheriting a stale roster from an inlined version range.</p>
     */
    private static ProbeProfile profileForVersion(final String cubismVersion, final String scenario) {
        if (IMAGE_SCENARIO.equals(scenario)) {
            if (!probeSupported(cubismVersion)) {
                throw new IllegalArgumentException(
                        "image performance diagnostics require a reviewed Cubism 5.3.x version");
            }
            return new ProbeProfile(cubismVersion, PerformanceProbeTargets.targetsFor(cubismVersion, true));
        }
        if (MEMORY_SCENARIO.equals(scenario) || STARTUP_SCENARIO.equals(scenario)) {
            if (!PROBE_GENERATIONS.contains(cubismVersion)) {
                throw new IllegalArgumentException(
                        "unsupported declared Cubism version for performance probe: " + cubismVersion);
            }
            return new ProbeProfile(cubismVersion, PerformanceProbeTargets.targetsFor(cubismVersion, false));
        }
        if (WORKFLOWS_SCENARIO.equals(scenario)) {
            if (!PROBE_GENERATIONS.contains(cubismVersion)) {
                throw new IllegalArgumentException(
                        "unsupported declared Cubism version for performance probe: " + cubismVersion);
            }
            return new ProbeProfile(cubismVersion, PerformanceProbeTargets.targetsFor(cubismVersion, false, true));
        }
        if (!CAMERA_SCENARIO.equals(scenario) && !EDIT_SCENARIO.equals(scenario)) {
            throw new IllegalArgumentException("unsupported performance probe scenario");
        }
        if (!probeSupported(cubismVersion)) {
            throw new IllegalArgumentException(
                    "unsupported declared Cubism version for performance probe: " + cubismVersion);
        }
        return new ProbeProfile(cubismVersion, PerformanceProbeTargets.targetsFor(cubismVersion, false));
    }

    /**
     * @param cubismVersion the declared Cubism Editor version
     * @return whether the reviewed table admits the timing probe on that version
     */
    public static boolean probeSupported(final String cubismVersion) {
        return PROBE_GENERATIONS.contains(cubismVersion)
                && TargetClassTable.flag(PROBE_TABLE, cubismVersion, PROBE_SUPPORTED_FLAG);
    }

    /**
     * Executes {@code install}.
     *
     * @param capture the capture
     * @param scenario the scenario
     * @param delay the delay
     * @param duration the duration
     * @param output the output
     * @param runId the runId
     * @param rollbackOutput the rollbackOutput
     * @throws Exception if the operation fails
     */
    public void install(
            final boolean capture,
            final String scenario,
            final Duration delay,
            final Duration duration,
            final Path output,
            final String runId,
            final Path rollbackOutput)
            throws Exception {
        if (!installed.compareAndSet(false, true)) return;
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        this.runId = runId;
        this.rollbackOutput =
                rollbackOutput == null ? null : rollbackOutput.toAbsolutePath().normalize();
        this.variant = capture ? "on" : "off";
        this.scenario = scenario;
        try {
            BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                @Override
                public Instrumentation instrumentation() {
                    return instrumentation;
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    return prepareAndRegisterProbe();
                }

                @Override
                public void finishAfterRetransform() throws Exception {
                    finishProbeAfterRetransform(capture, scenario, delay, duration, output);
                }

                @Override
                public void weave() throws Exception {
                    final List<Class<?>> loadedTargets = prepareAndRegisterProbe();
                    VerifiedHookInstallerSupport.retransformAll(instrumentation, loadedTargets);
                    finishProbeAfterRetransform(capture, scenario, delay, duration, output);
                }

                @Override
                public void resetAfterBatchRollback() {
                    close();
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            throw failure;
        }
    }

    private List<Class<?>> prepareAndRegisterProbe() {
        PerformanceProbeCarrier.install(callback);
        HookInstrumentation.addTargetedTransformer(
                instrumentation,
                transformer,
                true,
                targets.stream()
                        .map(PerformanceProbeMethodTransformer.Target::ownerInternalName)
                        .collect(Collectors.toUnmodifiableSet()));
        final List<String> targetNames = targets.stream()
                .map(target -> target.ownerInternalName().replace('/', '.'))
                .distinct()
                .toList();
        final List<Class<?>> loadedTargets = loadedClasses()
                .select(
                        hostClassLoader,
                        loaded -> targetNames.contains(loaded.getName()) && instrumentation.isModifiableClass(loaded));
        transformed.addAll(loadedTargets);
        return loadedTargets;
    }

    private void finishProbeAfterRetransform(
            final boolean capture,
            final String scenario,
            final Duration delay,
            final Duration duration,
            final Path output)
            throws InterruptedException {
        awaitAdmission();
        admitted.set(true);
        if (capture) scheduleCapture(scenario, delay, duration, output);
        startTriggerWatch();
    }

    /**
     * Starts the daemon trigger watch. On the exact Cubism host the JVM exits
     * through a native path and Java shutdown hooks do not run, so the
     * rollback manifest must be published on a deterministic trigger while the
     * JVM is still alive: when {@code rollbackOutput}.trigger appears, this
     * thread calls {@link #close()} (restore bytecode + publish manifest) and
     * stops. The watch also stops on {@code close()} from any other path via
     * the {@code installed} flag. Never blocks {@link #install()}.
     */
    private void startTriggerWatch() {
        final Path rollback = rollbackOutput;
        if (rollback == null) return;
        final Path trigger = rollback.resolveSibling(rollback.getFileName() + ".trigger");
        final Path triggerName = trigger.getFileName();
        final Path parent = trigger.toAbsolutePath().normalize().getParent();
        if (parent == null) return;
        final Thread watch = new Thread(
                () -> {
                    if (handleTriggerIfPresent(trigger)) return;
                    try {
                        Files.createDirectories(parent);
                    } catch (IOException failure) {
                        dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                "performance-probe",
                                "Performance probe trigger directory setup failed safely",
                                failure);
                        return;
                    }
                    try (WatchService watchService = FileSystems.getDefault().newWatchService()) {
                        triggerWatchService = watchService;
                        if (!installed.get()) return;
                        parent.register(
                                watchService,
                                StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_MODIFY);
                        if (handleTriggerIfPresent(trigger)) return;
                        while (installed.get()) {
                            final WatchKey key = watchService.take();
                            boolean matched = false;
                            for (WatchEvent<?> event : key.pollEvents()) {
                                final Object context = event.context();
                                if (event.kind() == StandardWatchEventKinds.OVERFLOW
                                        || (context instanceof Path changed && changed.equals(triggerName))) {
                                    matched = true;
                                }
                            }
                            if ((matched || Files.isRegularFile(trigger)) && handleTriggerIfPresent(trigger)) {
                                return;
                            }
                            if (!key.reset()) {
                                return;
                            }
                        }
                    } catch (ClosedWatchServiceException closed) {
                        // Expected on close().
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                "performance-probe", "Performance probe trigger watch failed safely", failure);
                    } finally {
                        triggerWatchService = null;
                    }
                },
                "turboism-probe-trigger");
        watch.setDaemon(true);
        watch.start();
    }

    private boolean handleTriggerIfPresent(final Path trigger) {
        if (!installed.get() || !Files.isRegularFile(trigger)) {
            return false;
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.info("performance-probe", "Performance probe trigger detected");
        try {
            close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "performance-probe", "Performance probe trigger close failed safely", failure);
        }
        return true;
    }

    /**
     * Awaits admission with a bounded deadline using event-driven notifications
     * from {@link PerformanceProbeMethodTransformer}. Render-target classes load
     * with the modeling document, after the agent attaches, and are instrumented
     * on load by this canRetransform transformer; admission succeeds once all
     * owners are transformed and every selector matched exactly once. On
     * deadline with incomplete admission, fail closed exactly as the former
     * immediate check did.
     */
    private void awaitAdmission() throws InterruptedException {
        final boolean allowLazyWorkflows = WORKFLOWS_SCENARIO.equals(scenario)
                || MEMORY_SCENARIO.equals(scenario)
                || STARTUP_SCENARIO.equals(scenario);
        final List<PerformanceProbeMethodTransformer.Target> requiredTargets = allowLazyWorkflows
                ? targets.stream().filter(t -> !t.metric().isCoreWorkflow()).toList()
                : targets;
        final Set<String> owners = requiredTargets.stream()
                .map(PerformanceProbeMethodTransformer.Target::ownerInternalName)
                .collect(Collectors.toUnmodifiableSet());
        final Object admissionMonitor = new Object();
        final AutoCloseable subscription = transformer.addWeaveListener(() -> {
            synchronized (admissionMonitor) {
                admissionMonitor.notifyAll();
            }
        });
        try {
            final long deadline = System.nanoTime() + ADMISSION_TIMEOUT.toNanos();
            synchronized (admissionMonitor) {
                while (true) {
                    final Set<String> transformedOwners = transformer.wovenOwners();
                    final var counts = transformer.matchCounts();
                    final boolean everySelectorSingle = requiredTargets.stream()
                            .allMatch(target -> Integer.valueOf(1).equals(counts.get(target)));
                    if (transformedOwners.containsAll(owners) && everySelectorSingle) return;
                    final long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        final Set<String> missing = new TreeSet<>(owners);
                        missing.removeAll(transformedOwners);
                        final List<String> badSelectors = requiredTargets.stream()
                                .filter(target -> !Integer.valueOf(1).equals(counts.get(target)))
                                .map(target -> target.ownerInternalName()
                                        + "."
                                        + target.methodName()
                                        + "="
                                        + counts.get(target))
                                .toList();
                        throw new IllegalStateException("performance probe target admission was incomplete after "
                                + ADMISSION_TIMEOUT.toSeconds() + "s; missing owners=" + missing
                                + ", selectors=" + badSelectors);
                    }
                    final long waitMillis = TimeUnit.NANOSECONDS.toMillis(remainingNanos);
                    final int waitNanos = (int) (remainingNanos % 1_000_000L);
                    // ast-grep-ignore: no-sleep-polling-loop (deadline-bounded probe target admission wait)
                    admissionMonitor.wait(waitMillis, waitNanos);
                }
            }
        } finally {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // Listener removal is in-memory and never fails.
            }
        }
    }

    /**
     * Currently loaded classes this transformer actually instrumented, pinned to the host loader.
     *
     * <p>The close path runs long after the install pass, so it samples the JVM again instead of
     * reusing the phase snapshot.</p>
     */
    private List<Class<?>> currentlyLoadedTargets() {
        final Set<String> instrumentedOwners = transformer.wovenOwners();
        return VerifiedHookInstallerSupport.captureFreshLoadedClasses(instrumentation)
                .select(
                        hostClassLoader,
                        candidate ->
                                instrumentedOwners.contains(candidate.getName().replace('.', '/'))
                                        && instrumentation.isModifiableClass(candidate));
    }

    /**
     * @return the phase snapshot this installer was handed, or a fresh one when it installs on its
     *     own outside a phase pass
     */
    private LoadedClassIndex loadedClasses() {
        return loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation);
    }

    private void appendCarrier(final Path carrierJar) throws IOException {
        instrumentation.appendToSystemClassLoaderSearch(new JarFile(carrierJar.toFile()));
    }

    private void scheduleCapture(
            final String scenario, final Duration delay, final Duration duration, final Path output) {
        final boolean monitorSession = MEMORY_SCENARIO.equals(scenario) || WORKFLOWS_SCENARIO.equals(scenario);
        // ast-grep-ignore: no-self-rescheduling-timer (user-enabled performance probe capture start delay)
        reporter.schedule(
                () -> {
                    final long started = System.currentTimeMillis();
                    if (!recorder.startCapture()) {
                        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                                "performance-probe", "Performance probe capture rejected safely");
                        return;
                    }
                    final PerformanceProbeSessionMonitor monitor =
                            monitorSession ? new PerformanceProbeSessionMonitor(recorder) : null;
                    if (monitor != null) {
                        sessionMonitor = monitor;
                        monitor.start();
                    }
                    PerformanceProbeCarrier.enable(metricMask(scenario));
                    // ast-grep-ignore: no-self-rescheduling-timer (user-enabled probe capture stop deadline)
                    reporter.schedule(
                            () -> {
                                PerformanceProbeCarrier.disable();
                                recorder.stopCapture();
                                if (!recorder.awaitQuiescence(5_000L)) recorder.fail();
                                final var memorySnapshot = monitor == null ? null : monitor.snapshot();
                                if (monitor != null) {
                                    monitor.close();
                                    if (sessionMonitor == monitor) {
                                        sessionMonitor = null;
                                    }
                                }
                                try {
                                    final PerformanceProbeStartupTimeline.Snapshot startupSnapshot =
                                            startupTimeline == null ? null : startupTimeline.snapshot();
                                    new PerformanceProbeReportWriter()
                                            .write(
                                                    output,
                                                    cubismVersion,
                                                    artifactSha256,
                                                    scenario,
                                                    started,
                                                    System.currentTimeMillis(),
                                                    recorder.snapshot(memorySnapshot, startupSnapshot));
                                } catch (Throwable failure) {
                                    FatalErrors.rethrowIfFatal(failure);
                                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                            "performance-probe", "Performance probe report failed safely", failure);
                                }
                            },
                            duration.toSeconds(),
                            TimeUnit.SECONDS);
                },
                delay.toSeconds(),
                TimeUnit.SECONDS);
    }

    private long metricMask(final String scenario) {
        if (scenario.equals(IMAGE_SCENARIO) || scenario.equals(WORKFLOWS_SCENARIO)) {
            long mask = 0;
            for (PerformanceProbeMethodTransformer.Target target : targets)
                mask |= target.metric().mask();
            return mask;
        }
        long mask = PerformanceProbeMetric.RENDER_SCENE.mask()
                | PerformanceProbeMetric.MODELING_PRE_RENDER_UPDATE.mask()
                | PerformanceProbeMetric.RENDER_SYSTEM.mask()
                | PerformanceProbeMetric.SCENE_TRAVERSAL.mask()
                | PerformanceProbeMetric.RENDERER_DISPATCH.mask();
        if (scenario.equals(EDIT_SCENARIO)) {
            mask |= PerformanceProbeMetric.UPDATE_MODEL_INSTANCES.mask()
                    | PerformanceProbeMetric.REINIT_MODEL_INSTANCE_EXE.mask();
        }
        return mask;
    }

    @Override
    public void close() {
        if (!installed.get()) {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    "performance-probe", "Performance probe close skipped because it is not installed");
            return;
        }
        if (!installed.compareAndSet(true, false)) return;
        dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                "performance-probe", "Performance probe close started; admitted=" + admitted.get());
        recorder.stopCapture();
        PerformanceProbeCarrier.disable();
        final PerformanceProbeSessionMonitor monitor = sessionMonitor;
        sessionMonitor = null;
        if (monitor != null) {
            monitor.close();
        }
        final WatchService watch = triggerWatchService;
        triggerWatchService = null;
        if (watch != null) {
            try {
                watch.close();
            } catch (IOException ignored) {
                // Best-effort wakeup for the daemon watch thread.
            }
        }
        reporter.shutdownNow();
        instrumentation.removeTransformer(transformer);
        Throwable cleanupFailure = null;
        try {
            final Set<Class<?>> restoreTargets = new LinkedHashSet<>(transformed);
            restoreTargets.addAll(currentlyLoadedTargets());
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    "performance-probe", "Restoring " + restoreTargets.size() + " performance probe targets");
            try {
                VerifiedHookInstallerSupport.retransformAll(
                        instrumentation,
                        restoreTargets.stream()
                                .filter(instrumentation::isModifiableClass)
                                .toList());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                cleanupFailure = failure;
            }
            transformed.clear();
        } finally {
            PerformanceProbeCarrier.clear(callback);
        }
        if (cleanupFailure != null) {
            throw new IllegalStateException("performance probe bytecode restoration failed", cleanupFailure);
        }
        publishRollbackManifest();
    }

    /**
     * Publishes the rollback-evidence manifest from the restoration the close sequence actually
     * performed. Throws on any partial or failed evidence so the failure stays visible through the
     * probe cleanup diagnostic; nothing is written on failure.
     */
    private void publishRollbackManifest() {
        if (!admitted.get() || runId == null || rollbackOutput == null) return;
        try {
            new PerformanceProbeRollbackWriter()
                    .write(
                            rollbackOutput,
                            cubismVersion,
                            artifactSha256,
                            runId,
                            variant,
                            scenario,
                            targets,
                            transformer.matchCounts());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("performance probe rollback manifest failed", failure);
        }
    }

    /** Bootstrap contract type {@code ProbeProfile}. */
    public record ProbeProfile(String cubismVersion, List<PerformanceProbeMethodTransformer.Target> targets) {
        /**
         * Creates a new {@code ProbeProfile} instance.
         *
         * @param cubismVersion the cubismVersion
         * @param targets the targets
         */
        public ProbeProfile {
            Objects.requireNonNull(cubismVersion, "cubismVersion");
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            if (targets.isEmpty()) {
                throw new IllegalArgumentException("performance probe targets must not be empty");
            }
        }
    }
}
