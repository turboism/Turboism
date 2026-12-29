package dev.turboism.script.host;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Package-private collaborator for Linux bubblewrap ({@code bwrap}) and Landlock LSM worker
 * confinement strategies.
 */
final class LinuxWorkerSandbox {

    private static final Path LINUX_LANDLOCK_LSM_LIST = Path.of("/sys/kernel/security/lsm");
    private static final Path LINUX_KERNEL_OSRELEASE = Path.of("/proc/sys/kernel/osrelease");
    private static final String BWRAP_BINARY_NAME = "bwrap";
    private static final long BWRAP_PROBE_TIMEOUT_SECONDS = 3L;
    private static final Map<Path, Boolean> BWRAP_USABILITY_CACHE = new ConcurrentHashMap<>();

    private LinuxWorkerSandbox() {}

    static PythonWorkerSandbox.PreparedLaunch prepare(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final String endpointUri,
            final PythonWorkerSandbox.SandboxPolicy policy,
            final boolean failClosed,
            final boolean landlockListed,
            final boolean landlockSupportsNetwork,
            final Optional<Path> bwrap,
            final Consumer<String> diagnostics)
            throws IOException {
        final PythonWorkerSandbox.SandboxPolicy effective =
                policy == null ? PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE : policy;
        final boolean loopbackTcp = isLoopbackTcpEndpoint(endpointUri);
        final boolean networkIsolationRequired = !effective.allowNetworkFetch();

        if (!networkIsolationRequired) {
            if (bwrap.isPresent()) {
                final List<String> wrapped = buildBwrapCommand(
                        bwrap.get(),
                        baseCommand,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effective);
                env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
                return new PythonWorkerSandbox.PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
            }
            if (landlockListed) {
                env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
            }
            return PythonWorkerSandbox.handleUnavailable(
                    baseCommand,
                    env,
                    "Linux Landlock LSM and bubblewrap (bwrap) are unavailable on this kernel/environment",
                    failClosed,
                    diagnostics);
        }

        // Network isolation IS required (turboism.network.fetch is absent).
        if (loopbackTcp) {
            // Loopback TCP cannot use bwrap --unshare-net; only Landlock ABI >= v4 port-scoped TCP
            // rules provide OS-level outbound network confinement for loopback TCP IPC.
            if (landlockListed && landlockSupportsNetwork) {
                env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
            }
            final String reason =
                    "Linux loopback TCP IPC fallback leaves outbound network open without Landlock ABI >= v4";
            if (failClosed) {
                diagnostics.accept("SECURITY WARNING: " + reason + " — aborting due to fail-closed policy.");
                throw new IOException(reason + " and fail-closed policy is enabled");
            }
            diagnostics.accept(
                    "SECURITY WARNING: " + reason
                            + "; enforcing available filesystem confinement with PEP 578 audit hook and reporting osConfined=false.");
            if (bwrap.isPresent()) {
                final List<String> wrapped = buildBwrapCommand(
                        bwrap.get(),
                        baseCommand,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effective);
                env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
                return new PythonWorkerSandbox.PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", false);
            }
            if (landlockListed) {
                env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", false);
            }
            env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "audit-hook-only");
            return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "audit-hook-only", false);
        }

        // Unix domain socket IPC with network isolation required: prefer bwrap mount+net namespace
        // isolation so sibling workers are hidden and read-only roots are kernel-mounted read-only.
        if (bwrap.isPresent()) {
            final List<String> wrapped = buildBwrapCommand(
                    bwrap.get(), baseCommand, workspace, sdkDir, unixSocketDir, workersRoot, endpointUri, effective);
            env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
            return new PythonWorkerSandbox.PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
        }
        if (landlockListed && landlockSupportsNetwork) {
            env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
        }
        if (landlockListed) {
            final String reason = "Linux Landlock ABI < v4 does not restrict TCP connections and bwrap is unavailable";
            if (failClosed) {
                diagnostics.accept("SECURITY WARNING: " + reason + " — aborting due to fail-closed policy.");
                throw new IOException(reason + " and fail-closed policy is enabled");
            }
            diagnostics.accept(
                    "SECURITY WARNING: " + reason
                            + "; enforcing Landlock filesystem confinement with PEP 578 audit hook for network isolation and reporting osConfined=false.");
            env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PythonWorkerSandbox.PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", false);
        }
        return PythonWorkerSandbox.handleUnavailable(
                baseCommand,
                env,
                "Linux Landlock LSM and bubblewrap (bwrap) are unavailable on this kernel/environment",
                failClosed,
                diagnostics);
    }

    static List<String> buildBwrapCommand(
            final Path bwrapExecutable,
            final List<String> baseCommand,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final String endpointUri,
            final PythonWorkerSandbox.SandboxPolicy policy) {
        final PythonWorkerSandbox.SandboxPolicy effective =
                policy == null ? PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE : policy;
        final List<String> wrapped = new ArrayList<>();
        wrapped.add(bwrapExecutable.toString());
        if (effective.allowFileWrite()) {
            wrapped.add("--bind");
            wrapped.add("/");
            wrapped.add("/");
        } else {
            wrapped.add("--ro-bind");
            wrapped.add("/");
            wrapped.add("/");
        }
        wrapped.add("--dev");
        wrapped.add("/dev");
        wrapped.add("--proc");
        wrapped.add("/proc");
        if (workersRoot != null) {
            // Hide sibling worker directories and SharedMemoryArena files before binding this worker's directory.
            wrapped.add("--tmpfs");
            wrapped.add(workersRoot.toAbsolutePath().normalize().toString());
        }
        if (!effective.allowFileWrite()) {
            final LinkedHashSet<Path> writableDirs = new LinkedHashSet<>();
            writableDirs.add(workspace.toAbsolutePath().normalize());
            if (unixSocketDir != null) {
                writableDirs.add(unixSocketDir.toAbsolutePath().normalize());
            }
            writableDirs.addAll(effective.extraWriteRoots());
            for (Path dir : writableDirs) {
                final String dirStr = dir.toAbsolutePath().normalize().toString();
                wrapped.add("--bind");
                wrapped.add(dirStr);
                wrapped.add(dirStr);
            }
        } else if (workersRoot != null) {
            final String workerStr = workspace.toAbsolutePath().normalize().toString();
            wrapped.add("--bind");
            wrapped.add(workerStr);
            wrapped.add(workerStr);
        }
        final LinkedHashSet<Path> readOnlyDirs = new LinkedHashSet<>();
        readOnlyDirs.add(sdkDir.toAbsolutePath().normalize());
        readOnlyDirs.addAll(effective.readOnlyProtectedRoots());
        for (Path dir : readOnlyDirs) {
            final String dirStr = dir.toAbsolutePath().normalize().toString();
            wrapped.add("--ro-bind");
            wrapped.add(dirStr);
            wrapped.add(dirStr);
        }
        if (!effective.allowNetworkFetch() && !isLoopbackTcpEndpoint(endpointUri)) {
            wrapped.add("--unshare-net");
        }
        wrapped.add("--die-with-parent");
        wrapped.add("--");
        wrapped.addAll(baseCommand);
        return List.copyOf(wrapped);
    }

    static boolean isLoopbackTcpEndpoint(final String endpointUri) {
        return endpointUri != null && endpointUri.startsWith("tcp://127.0.0.1:");
    }

    static boolean isLandlockListed() {
        try {
            if (!Files.isReadable(LINUX_LANDLOCK_LSM_LIST)) return false;
            final String content = Files.readString(LINUX_LANDLOCK_LSM_LIST, StandardCharsets.UTF_8);
            for (String token : content.trim().split(",")) {
                if ("landlock".equals(token.trim())) return true;
            }
            return false;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Returns whether the running Linux kernel is at least 6.7 (when Landlock ABI v4 TCP rules
     * were introduced).
     */
    static boolean isLandlockNetworkSupported() {
        String release = null;
        try {
            if (Files.isReadable(LINUX_KERNEL_OSRELEASE)) {
                release = Files.readString(LINUX_KERNEL_OSRELEASE, StandardCharsets.UTF_8)
                        .trim();
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to os.version system property
        }
        if (release == null || release.isBlank()) {
            release = System.getProperty("os.version", "");
        }
        return isKernelAtLeast(release, 6, 7);
    }

    static boolean isKernelAtLeast(final String release, final int minMajor, final int minMinor) {
        if (release == null || release.isBlank()) {
            return false;
        }
        final String[] parts = release.trim().split("[^0-9]+");
        if (parts.length < 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            return false;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            return major > minMajor || (major == minMajor && minor >= minMinor);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    static Optional<Path> findUsableBwrap() {
        final Optional<Path> candidate = findExecutableOnPath(BWRAP_BINARY_NAME);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        final Path executable = candidate.get();
        final boolean usable = BWRAP_USABILITY_CACHE.computeIfAbsent(executable, LinuxWorkerSandbox::probeBwrapUsable);
        return usable ? Optional.of(executable) : Optional.empty();
    }

    /** Probes whether bubblewrap can create unprivileged mount namespaces on this host. */
    private static boolean probeBwrapUsable(final Path bwrapExecutable) {
        Process process = null;
        try {
            process = new ProcessBuilder(bwrapExecutable.toString(), "--ro-bind", "/", "/", "--", "true")
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            final boolean finished = process.waitFor(BWRAP_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException | RuntimeException ignored) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return false;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static Optional<Path> findExecutableOnPath(final String binaryName) {
        final String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) return Optional.empty();
        for (String dir : pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue;
            try {
                final Path candidate =
                        Path.of(dir.trim()).resolve(binaryName).toAbsolutePath().normalize();
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return Optional.of(candidate);
                }
            } catch (RuntimeException ignored) {
                // Ignore invalid PATH entry
            }
        }
        return Optional.empty();
    }
}
