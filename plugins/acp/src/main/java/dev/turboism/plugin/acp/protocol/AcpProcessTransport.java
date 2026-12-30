package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentLocator;
import dev.turboism.plugin.acp.support.SystemProxyEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Native process transport for a user-installed ACP agent executable. */
public final class AcpProcessTransport implements AcpTransport {

    /** Upper bound for waiting on a process tree after a forcible termination request. */
    private static final long TREE_EXIT_WAIT_MILLIS = 3000L;
    /** Wait applied when the caller grants no graceful window; survivors still get a forcible request. */
    private static final long MINIMUM_EXIT_WAIT_MILLIS = 100L;
    /** Upper bound for waiting on the launch process itself after a termination request. */
    private static final long MAXIMUM_PARENT_EXIT_WAIT_MILLIS = 1000L;
    /** Margin added to the graceful window so forced exit has time to complete. */
    private static final long EXIT_WAIT_MARGIN_MILLIS = 2250L;
    /** Bounded wait for a POSIX {@code kill} helper invocation. */
    private static final long SIGNAL_HELPER_TIMEOUT_MILLIS = 2000L;

    private static final String PERL_SETSID_EXEC = "POSIX::setsid(); exec { $ARGV[0] } @ARGV; exit 127";
    private static final String PYTHON_SETSID_EXEC =
            "import os, sys\ntry:\n os.setsid()\nexcept OSError:\n pass\nos.execvp(sys.argv[1], sys.argv[1:])";

    private final Process process;
    private final boolean processGroupIsolated;

    enum PosixGroupLauncher {
        SETSID,
        PERL,
        PYTHON3,
        NONE
    }

    record LaunchCommand(List<String> argv, boolean processGroupIsolated) {}

    private AcpProcessTransport(final Process process, final boolean processGroupIsolated) {
        this.process = Objects.requireNonNull(process, "process");
        this.processGroupIsolated = processGroupIsolated;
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
        final LaunchCommand resolved = posixProcessGroupLaunch(command(launch));
        final ProcessBuilder builder = new ProcessBuilder(resolved.argv());
        builder.directory(launch.workingDirectory().toFile());
        builder.redirectErrorStream(false);
        builder.environment().put("NO_COLOR", "1");
        builder.environment().putAll(launch.environment());
        AgentLocator.augmentWindowsPath(builder.environment());
        SystemProxyEnvironment.apply(builder.environment());
        if (validationJavaBridge(launch)) {
            stripJavaOptionVariables(builder.environment());
        }
        return new AcpProcessTransport(builder.start(), resolved.processGroupIsolated());
    }

    static LaunchCommand posixProcessGroupLaunch(final List<String> argv) {
        final String osName = System.getProperty("os.name", "");
        if (isWindows(osName) || argv.isEmpty()) {
            return new LaunchCommand(argv, false);
        }
        final Path setsid = findExecutable("setsid");
        if (setsid != null) {
            return posixProcessGroupLaunch(argv, osName, PosixGroupLauncher.SETSID, setsid.toString());
        }
        final Path perl = findExecutable("perl");
        if (perl != null) {
            return posixProcessGroupLaunch(argv, osName, PosixGroupLauncher.PERL, perl.toString());
        }
        final Path python3 = findExecutable("python3");
        if (python3 != null) {
            return posixProcessGroupLaunch(argv, osName, PosixGroupLauncher.PYTHON3, python3.toString());
        }
        return new LaunchCommand(argv, false);
    }

    static LaunchCommand posixProcessGroupLaunch(
            final List<String> argv,
            final String operatingSystem,
            final PosixGroupLauncher launcher,
            final String launcherExecutable) {
        if (isWindows(operatingSystem) || argv.isEmpty() || launcher == null || launcher == PosixGroupLauncher.NONE) {
            return new LaunchCommand(argv, false);
        }
        final List<String> wrapped = new ArrayList<>(argv.size() + 6);
        switch (launcher) {
            case SETSID -> {
                wrapped.add(launcherExecutable);
                wrapped.add("--");
                wrapped.addAll(argv);
            }
            case PERL -> {
                wrapped.add(launcherExecutable);
                wrapped.add("-MPOSIX=setsid");
                wrapped.add("-e");
                wrapped.add(PERL_SETSID_EXEC);
                wrapped.add("--");
                wrapped.addAll(argv);
            }
            case PYTHON3 -> {
                wrapped.add(launcherExecutable);
                wrapped.add("-c");
                wrapped.add(PYTHON_SETSID_EXEC);
                wrapped.addAll(argv);
            }
            case NONE -> {
                return new LaunchCommand(argv, false);
            }
        }
        return new LaunchCommand(List.copyOf(wrapped), true);
    }

    private static boolean isWindows(final String operatingSystem) {
        return Objects.requireNonNullElse(operatingSystem, "")
                .toLowerCase(Locale.ROOT)
                .startsWith("windows");
    }

    private static Path findExecutable(final String name) {
        for (String standardDir : List.of("/usr/bin", "/bin", "/usr/local/bin")) {
            final Path candidate = Path.of(standardDir, name);
            if (isExecutableFile(candidate)) {
                return candidate;
            }
        }
        final String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return null;
        }
        for (String entry : pathEnv.split(java.io.File.pathSeparator)) {
            if (entry.isBlank()) continue;
            final Path candidate = Path.of(entry, name);
            if (isExecutableFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean isExecutableFile(final Path candidate) {
        return Files.exists(candidate) && !Files.isDirectory(candidate) && Files.isExecutable(candidate);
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
        return dev.turboism.plugin.acp.support.WindowsCommandShim.wrap(argv);
    }

    /**
     * Handles windows command shim.
     *
     * @param argv the argv
     * @param operatingSystem the operating system
     * @return the result
     */
    public static List<String> windowsCommandShim(final List<String> argv, final String operatingSystem) {
        return dev.turboism.plugin.acp.support.WindowsCommandShim.wrap(argv, operatingSystem);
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

    /**
     * Terminates the launched process and its descendants.
     *
     * <p>On POSIX platforms launched into an isolated process group, {@code SIGTERM} and
     * {@code SIGKILL} are delivered to {@code -<pgid>} alongside event-driven waits on
     * {@link Process#waitFor(long, TimeUnit)} and {@link ProcessHandle#onExit()}. On Windows or
     * minimal POSIX environments without a process-group launcher, falls back to direct process
     * tree teardown.</p>
     */
    @Override
    public void terminate(final Duration grace) {
        final long millis = Math.max(0L, Objects.requireNonNull(grace, "grace").toMillis());
        if (!processGroupIsolated) {
            terminateDirectProcess(millis);
            return;
        }
        terminateProcessGroup(millis);
    }

    private void terminateProcessGroup(final long millis) {
        final long pgid = process.pid();
        final List<ProcessHandle> tree = descendantsDeepestFirst();
        boolean interrupted = signalProcessGroup("TERM", pgid);
        tree.forEach(ProcessHandle::destroy);
        process.destroy();
        if (millis > 0L && !interrupted) {
            final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
            try {
                process.waitFor(millis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException failure) {
                interrupted = true;
            }
            if (!interrupted) {
                final long remainingMillis = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
                if (remainingMillis > 0L) {
                    interrupted = awaitGone(tree, remainingMillis);
                }
            }
        }
        if (signalProcessGroup("KILL", pgid)) {
            interrupted = true;
        }
        tree.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) process.destroyForcibly();
        if (!interrupted) {
            interrupted = awaitGone(
                    tree,
                    Math.max(
                            MINIMUM_EXIT_WAIT_MILLIS,
                            Math.min(TREE_EXIT_WAIT_MILLIS, millis + EXIT_WAIT_MARGIN_MILLIS)));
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

    private static boolean signalProcessGroup(final String signal, final long pgid) {
        if (!isSafeTargetProcessGroup(pgid)) {
            return false;
        }
        final Path killPath = findExecutable("kill");
        final String killBinary = killPath != null ? killPath.toString() : "kill";
        final ProcessBuilder builder = new ProcessBuilder(killBinary, "-s", signal, "--", "-" + pgid);
        builder.redirectInput(ProcessBuilder.Redirect.PIPE);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        try {
            final Process helper = builder.start();
            try {
                if (!helper.waitFor(SIGNAL_HELPER_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                    helper.destroyForcibly();
                }
            } catch (InterruptedException failure) {
                helper.destroyForcibly();
                return true;
            }
        } catch (IOException ignored) {
            // ESRCH or unavailable kill helper: fall through to ProcessHandle teardown.
        }
        return false;
    }

    static boolean isSafeTargetProcessGroup(final long pgid) {
        if (pgid <= 1L || pgid == ProcessHandle.current().pid()) {
            return false;
        }
        final long hostPgid = currentHostProcessGroupId();
        return hostPgid <= 0L || pgid != hostPgid;
    }

    private static long currentHostProcessGroupId() {
        final Path stat = Path.of("/proc/self/stat");
        if (!Files.isRegularFile(stat)) {
            return -1L;
        }
        try {
            final String content = Files.readString(stat);
            final int closeParen = content.lastIndexOf(')');
            if (closeParen < 0 || closeParen + 2 >= content.length()) {
                return -1L;
            }
            final String[] fields = content.substring(closeParen + 2).split("\\s+");
            if (fields.length > 2) {
                return Long.parseLong(fields[2]);
            }
        } catch (IOException | NumberFormatException ignored) {
            // Non-Linux or unreadable /proc/self/stat; PID guard still applies.
        }
        return -1L;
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
