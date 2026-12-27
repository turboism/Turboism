package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentLocator;
import dev.turboism.plugin.acp.support.SystemProxyEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Native process transport for a user-installed ACP agent executable. */
public final class AcpProcessTransport implements AcpTransport {

    /**
     * Fast sampling window after launch. A short-lived helper forked by the agent start-up path
     * exists only for a few milliseconds, so the sampler must observe it before it exits.
     */
    private static final long DESCENDANT_LAUNCH_SAMPLE_MILLIS = 10L;
    /** Steady-state sampling period; a long session must not traverse /proc at launch rate. */
    private static final long DESCENDANT_STEADY_SAMPLE_MILLIS = 400L;
    /** Duration of the launch window that uses {@link #DESCENDANT_LAUNCH_SAMPLE_MILLIS}. */
    private static final long DESCENDANT_LAUNCH_WINDOW_MILLIS = 200L;

    private static final long DESCENDANT_SAMPLER_JOIN_MILLIS = 250L;

    /** Upper bound for waiting on a process tree after a forcible termination request. */
    private static final long TREE_EXIT_WAIT_MILLIS = 3000L;
    /** Wait applied when the caller grants no graceful window; survivors still get a forcible request. */
    private static final long MINIMUM_EXIT_WAIT_MILLIS = 100L;
    /** Upper bound for waiting on the launch process itself after a termination request. */
    private static final long MAXIMUM_PARENT_EXIT_WAIT_MILLIS = 1000L;
    /** Margin added to the graceful window so forced exit has time to complete. */
    private static final long EXIT_WAIT_MARGIN_MILLIS = 2250L;

    private final Process process;
    private final java.util.Map<Long, ProcessHandle> retained = new ConcurrentHashMap<>();
    private final Thread descendantSampler;
    /** Released to wake a parked sampler for one more traversal. */
    private final java.util.concurrent.Semaphore samplerSignal = new java.util.concurrent.Semaphore(0);
    /** Latched by {@link #terminate} so a parked sampler exits after one final traversal. */
    private volatile boolean samplerStopRequested;

    private final long launchedAtNanos = System.nanoTime();

    private AcpProcessTransport(final Process process) {
        this.process = Objects.requireNonNull(process, "process");
        if (!samplesDescendantsInBackground(System.getProperty("os.name", ""))) {
            descendantSampler = null;
            return;
        }
        descendantSampler =
                new Thread(this::sampleDescendantsWhileParentLives, "turboism-acp-descendant-sampler-" + process.pid());
        descendantSampler.setDaemon(true);
        descendantSampler.start();
        // Exit is the last moment a descendant still reports this process as its parent. Sampling
        // immediately keeps a helper forked just before exit inside the retained set.
        process.onExit().thenRun(samplerSignal::release);
    }

    /**
     * Reports whether a background sampler retains descendants for the whole session.
     *
     * <p>Sampling relies on a descendant staying attached to the launch process. Windows batch
     * shims break that assumption when {@code cmd.exe} exits, so Windows captures the tree once
     * during {@link #terminate} instead of sampling it.</p>
     */
    static boolean samplesDescendantsInBackground(final String operatingSystem) {
        return !Objects.requireNonNullElse(operatingSystem, "")
                .toLowerCase(Locale.ROOT)
                .startsWith("windows");
    }

    /**
     * Starts the agent directly without a shell using the validated launch spec.
     *
     * @param configuration the configuration
     * @return the result
     * @throws IOException if spawning the agent process fails
     */
    public static AcpProcessTransport start(final AgentLaunchSpec configuration) throws IOException {
        final AgentLaunchSpec launch = Objects.requireNonNull(configuration, "configuration");
        final ProcessBuilder builder = new ProcessBuilder(command(launch));
        builder.directory(launch.workingDirectory().toFile());
        builder.redirectErrorStream(false);
        builder.environment().put("NO_COLOR", "1");
        builder.environment().putAll(launch.environment());
        AgentLocator.augmentWindowsPath(builder.environment());
        SystemProxyEnvironment.apply(builder.environment());
        if (validationJavaBridge(launch)) {
            stripJavaOptionVariables(builder.environment());
        }
        return new AcpProcessTransport(builder.start());
    }

    /** Removes inherited JVM option variables so a staged agent cannot attach into the child JVM. */
    static void stripJavaOptionVariables(final java.util.Map<String, String> environment) {
        environment
                .keySet()
                .removeIf(name -> "JAVA_TOOL_OPTIONS".equalsIgnoreCase(name)
                        || "_JAVA_OPTIONS".equalsIgnoreCase(name)
                        || "JDK_JAVA_OPTIONS".equalsIgnoreCase(name));
    }

    static List<String> command(final AgentLaunchSpec launch) {
        if (!validationJavaBridge(launch)) return windowsCommandShim(launch.command());
        final String classPath = System.getProperty("turboism.acp.validation.bridgeClassPath", "");
        final String configuration = System.getProperty("turboism.acp.validation.bridgeConfig", "");
        if (classPath.isBlank() || configuration.isBlank()) {
            throw new IllegalStateException("ACP validation bridge properties are unavailable");
        }
        final java.util.ArrayList<String> command = new java.util.ArrayList<>(List.of(
                launch.executable(),
                "-Dturboism.acp.validation.bridgeConfig=" + configuration,
                "-cp",
                classPath,
                "acp"));
        command.addAll(launch.command().subList(1, launch.command().size()));
        return List.copyOf(command);
    }

    /**
     * Wraps Windows batch shims ({@code .cmd}/{@code .bat}) in {@code cmd.exe}, which is the only
     * way CreateProcess can run them. Arguments inside the shim are quoted individually and must
     * not contain characters that remain live inside cmd double quotes ({@code "}, {@code %},
     * {@code !}) or that could break the outer {@code /s /c} parse.
     * @param argv the argv
     * @return the result
     */
    public static List<String> windowsCommandShim(final List<String> argv) {
        return windowsCommandShim(argv, System.getProperty("os.name", ""));
    }

    /**
     * Handles windows command shim.
     *
     * @param argv the argv
     * @param operatingSystem the operating system
     * @return the result
     */
    public static List<String> windowsCommandShim(final List<String> argv, final String operatingSystem) {
        if (!tracksWindowsShim(operatingSystem) || argv.isEmpty()) {
            return argv;
        }
        final String executable = argv.get(0).toLowerCase(Locale.ROOT);
        if (!executable.endsWith(".cmd") && !executable.endsWith(".bat")) return argv;
        final StringBuilder inner = new StringBuilder();
        for (String argument : argv) {
            inner.append(cmdQuoted(argument)).append(' ');
        }
        return List.of("cmd.exe", "/d", "/s", "/c", "\"" + inner.toString().strip() + "\"");
    }

    private static boolean tracksWindowsShim(final String operatingSystem) {
        return Objects.requireNonNullElse(operatingSystem, "")
                .toLowerCase(Locale.ROOT)
                .startsWith("windows");
    }

    private static String cmdQuoted(final String argument) {
        if (argument.chars()
                .anyMatch(value -> value < 0x20
                        || value == '"'
                        || value == '%'
                        || value == '!'
                        || value == '|'
                        || value == '<'
                        || value == '>'
                        || value == '&'
                        || value == '^')) {
            throw new IllegalArgumentException("agent command element cannot be passed through a Windows shell shim");
        }
        return "\"" + argument + "\"";
    }

    static boolean validationJavaBridge(final AgentLaunchSpec launch) {
        return Boolean.getBoolean("turboism.acp.validation.bridge")
                && launch.executable().toLowerCase(Locale.ROOT).endsWith("java.exe");
    }

    @Override
    public InputStream stdout() {
        return process.getInputStream();
    }

    @Override
    public InputStream stderr() {
        return process.getErrorStream();
    }

    @Override
    public OutputStream stdin() {
        return process.getOutputStream();
    }

    @Override
    public boolean isAlive() {
        return process.isAlive();
    }

    boolean retains(final long pid) {
        return retained.containsKey(pid);
    }

    /**
     * Performs bounded best-effort cleanup of descendants sampled throughout the direct process
     * lifetime. Retained handles let cleanup continue after the parent exits, but this is not
     * launch-time containment: a child can fork, exit or reparent between snapshots. Portable
     * process groups and Windows Job Objects require a native launch helper.
     */
    @Override
    public void terminate(final Duration grace) {
        final long millis = Math.max(0L, Objects.requireNonNull(grace, "grace").toMillis());
        if (descendantSampler == null) {
            terminateDirectProcess(millis);
            return;
        }
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        retainDescendants();
        boolean interrupted = false;
        do {
            retainDescendants();
            retained.values().stream()
                    .filter(ProcessHandle::isAlive)
                    .sorted(Comparator.comparingLong(ProcessHandle::pid).reversed())
                    .forEach(ProcessHandle::destroy);
            process.destroy();
            if (!anyAlive() || millis == 0L) break;
            try {
                process.waitFor(10L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException failure) {
                interrupted = true;
                break;
            }
        } while (System.nanoTime() < deadline);

        retainDescendants();
        samplerStopRequested = true;
        samplerSignal.release();
        if (joinSamplerInterrupted()) interrupted = true;
        retainDescendants();
        final java.util.List<ProcessHandle> survivors = retained.values().stream()
                .filter(ProcessHandle::isAlive)
                .sorted(Comparator.comparingLong(ProcessHandle::pid).reversed())
                .toList();
        survivors.forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) process.destroyForcibly();
        awaitExit(
                survivors,
                Math.max(
                        MAXIMUM_PARENT_EXIT_WAIT_MILLIS,
                        Math.min(TREE_EXIT_WAIT_MILLIS, millis + EXIT_WAIT_MARGIN_MILLIS)));
        try {
            process.waitFor(
                    Math.max(MINIMUM_EXIT_WAIT_MILLIS, Math.min(MAXIMUM_PARENT_EXIT_WAIT_MILLIS, millis)),
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException failure) {
            interrupted = true;
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /**
     * Terminates the direct process and the tree reachable from it.
     *
     * <p>The tree is captured before the first destroyed handle can exit, because Windows batch
     * shims hand their children to a reparented process: after {@code cmd.exe} exits, the live
     * {@code node.exe}, CLI worker, or bridge JVM no longer reports as a descendant.</p>
     */
    private void terminateDirectProcess(final long millis) {
        final java.util.List<ProcessHandle> tree = descendantsDeepestFirst();
        boolean interrupted = false;
        tree.forEach(ProcessHandle::destroy);
        process.destroy();
        if (millis > 0L) {
            try {
                process.waitFor(millis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException failure) {
                interrupted = true;
            }
            // A shim child can outlive the graceful window even when the parent already exited.
            if (!interrupted) interrupted = awaitGone(tree, millis);
        }
        tree.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) process.destroyForcibly();
        if (!interrupted) {
            interrupted = awaitGone(tree, Math.max(MINIMUM_EXIT_WAIT_MILLIS, millis + EXIT_WAIT_MARGIN_MILLIS));
        }
        try {
            process.waitFor(
                    Math.max(MINIMUM_EXIT_WAIT_MILLIS, Math.min(MAXIMUM_PARENT_EXIT_WAIT_MILLIS, millis)),
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException failure) {
            interrupted = true;
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /**
     * Returns the process tree below this process, ordered so children precede their parents.
     *
     * <p>Windows allocates increasing PIDs, so reverse PID order destroys a shim child before the
     * {@code cmd.exe} that would otherwise reparent it and hide it from later snapshots.</p>
     */
    private java.util.List<ProcessHandle> descendantsDeepestFirst() {
        return process.toHandle()
                .descendants()
                .sorted(Comparator.comparingLong(ProcessHandle::pid).reversed())
                .toList();
    }

    /** Waits for every handle to exit; returns whether the wait was interrupted. */
    private static boolean awaitGone(final java.util.List<ProcessHandle> handles, final long millis) {
        if (handles.isEmpty()) return false;
        final java.util.concurrent.CompletableFuture<?>[] exits = handles.stream()
                .filter(ProcessHandle::isAlive)
                .map(ProcessHandle::onExit)
                .toArray(java.util.concurrent.CompletableFuture[]::new);
        if (exits.length == 0) return false;
        try {
            java.util.concurrent.CompletableFuture.allOf(exits).get(millis, TimeUnit.MILLISECONDS);
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return true;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
            // Survivors already received a forcible termination request.
            return false;
        }
    }

    private void sampleDescendantsWhileParentLives() {
        while (!samplerStopRequested) {
            retainDescendants();
            if (!process.isAlive()) break;
            try {
                samplerSignal.tryAcquire(sampleIntervalMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        retainDescendants();
    }

    /**
     * Returns the sampling period for the current point in the session.
     *
     * <p>Launch uses the fast period so a helper forked during start-up is retained before it
     * exits. After {@link #DESCENDANT_LAUNCH_WINDOW_MILLIS} the sampler backs off to the steady
     * period, which cuts the steady-state process-tree traversal rate by an order of magnitude.</p>
     */
    private long sampleIntervalMillis() {
        return sampleIntervalMillis(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchedAtNanos));
    }

    /** Sampling period for an elapsed session time; the launch window uses the fast period. */
    static long sampleIntervalMillis(final long elapsedMillis) {
        return elapsedMillis < DESCENDANT_LAUNCH_WINDOW_MILLIS
                ? DESCENDANT_LAUNCH_SAMPLE_MILLIS
                : DESCENDANT_STEADY_SAMPLE_MILLIS;
    }

    private boolean joinSamplerInterrupted() {
        try {
            descendantSampler.join(DESCENDANT_SAMPLER_JOIN_MILLIS);
            return false;
        } catch (InterruptedException failure) {
            return true;
        }
    }

    private void retainDescendants() {
        retained.values().removeIf(handle -> !handle.isAlive());
        retainDescendants(process.toHandle());
        for (ProcessHandle handle : java.util.List.copyOf(retained.values())) {
            retainDescendants(handle);
        }
    }

    private void retainDescendants(final ProcessHandle root) {
        root.descendants().forEach(handle -> retained.putIfAbsent(handle.pid(), handle));
    }

    private boolean anyAlive() {
        return process.isAlive() || retained.values().stream().anyMatch(ProcessHandle::isAlive);
    }

    private static void awaitExit(final java.util.List<ProcessHandle> handles, final long millis) {
        if (handles.isEmpty()) return;
        final java.util.concurrent.CompletableFuture<?>[] exits =
                handles.stream().map(ProcessHandle::onExit).toArray(java.util.concurrent.CompletableFuture[]::new);
        try {
            java.util.concurrent.CompletableFuture.allOf(exits).get(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
            // Every survivor has already received a forcible termination request.
        }
    }

    /**
     * Handles await exit.
     *
     * @param timeoutNanos the timeout nanos
     * @return the result
     * @throws InterruptedException if the current thread is interrupted while waiting
     * @throws java.util.concurrent.TimeoutException if the process does not exit before the timeout
     */
    public int awaitExit(final long timeoutNanos) throws InterruptedException, java.util.concurrent.TimeoutException {
        if (!process.waitFor(Math.max(1L, timeoutNanos), TimeUnit.NANOSECONDS)) {
            throw new java.util.concurrent.TimeoutException("Harness probe timed out");
        }
        return process.exitValue();
    }

    @Override
    public void close() {
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
            // Process teardown remains the authoritative cleanup path.
        }
        terminate(Duration.ofSeconds(2));
    }
}
