package dev.turboism.script.host;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Configures layered OS-level confinement and PEP 578 audit-hook policy for the companion CPython
 * worker process launched by {@link PythonHostManager}.
 *
 * <p>Platform strategies:
 * <ul>
 *   <li>macOS: wraps worker launch in {@code /usr/bin/sandbox-exec} with a generated Seatbelt SBPL
 *       profile stored outside the worker write root, confining filesystem writes to the isolated
 *       per-worker directory, IPC socket directory, and any declared {@code extraWriteRoots} while
 *       explicitly denying writes to {@code sdkDir}, blocking sibling worker reads under
 *       {@code workersRoot}, blocking external outbound network access unless
 *       {@code turboism.network.fetch} is declared, and denying {@code process-fork} and
 *       {@code process-exec} unless {@code turboism.process.run} is declared.</li>
 *   <li>Linux: prefers {@code bwrap} mount namespace isolation when available (hiding sibling
 *       workers under {@code workersRoot}, mounting {@code sdkDir} and
 *       {@code readOnlyProtectedRoots} read-only, binding only the isolated per-worker directory
 *       and declared {@code extraWriteRoots} read-write, and passing {@code --unshare-net} for
 *       Unix domain socket IPC when {@code turboism.network.fetch} is absent), and falls back to
 *       kernel Landlock + {@code PR_SET_NO_NEW_PRIVS} in {@code turboism._runtime} (or uses
 *       Landlock ABI &gt;= v4 port-scoped TCP rules for loopback TCP IPC). Reports
 *       {@code osConfined=false} whenever outbound network access remains open without
 *       {@code turboism.network.fetch} (such as Landlock ABI &lt; v4 without {@code bwrap} or
 *       loopback TCP fallback without Landlock ABI &gt;= v4 port-scoped TCP rules).</li>
 *   <li>Windows: restricts per-worker directory ACLs to the current user via
 *       {@link AclFileAttributeView} and attaches the worker to a host-owned Win32 Job Object
 *       ({@code JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE} and {@code JOB_OBJECT_LIMIT_ACTIVE_PROCESS=1}
 *       unless {@code turboism.process.run} is declared). Because AppContainer / Restricted Token
 *       OS filesystem and network isolation is not available, reports {@code osConfined=false} and
 *       aborts startup when {@code failClosed} is enabled.</li>
 * </ul>
 */
final class PythonWorkerSandbox {

    static final String ENV_SANDBOX_MODE = "TURBOISM_PYTHON_SANDBOX_MODE";
    static final String ENV_ALLOWED_WRITE_ROOTS = "TURBOISM_PYTHON_ALLOWED_WRITE_ROOTS";
    static final String ENV_READ_ONLY_ROOTS = "TURBOISM_PYTHON_READ_ONLY_ROOTS";
    static final String ENV_OS_SANDBOX_BACKEND = "TURBOISM_PYTHON_OS_SANDBOX";
    static final String ENV_SANDBOX_FAIL_CLOSED = "TURBOISM_PYTHON_SANDBOX_FAIL_CLOSED";
    static final String ENV_SANDBOX_PERMISSIONS = "TURBOISM_PYTHON_SANDBOX_PERMISSIONS";
    static final String ENV_WORKERS_ROOT = "TURBOISM_PYTHON_WORKERS_ROOT";

    static final String PERM_FILE_WRITE = "turboism.file.write";
    static final String PERM_NETWORK_FETCH = "turboism.network.fetch";
    static final String PERM_PROCESS_RUN = "turboism.process.run";

    private static final Path MACOS_SANDBOX_EXEC = Path.of("/usr/bin/sandbox-exec");
    private static final Path LINUX_LANDLOCK_LSM_LIST = Path.of("/sys/kernel/security/lsm");
    private static final Path LINUX_KERNEL_OSRELEASE = Path.of("/proc/sys/kernel/osrelease");
    private static final String BWRAP_BINARY_NAME = "bwrap";
    private static final long BWRAP_PROBE_TIMEOUT_SECONDS = 3L;
    private static final Map<Path, Boolean> BWRAP_USABILITY_CACHE = new ConcurrentHashMap<>();

    enum OsFamily {
        MACOS,
        LINUX,
        WINDOWS,
        OTHER;

        static OsFamily current() {
            return detect(System.getProperty("os.name", ""));
        }

        static OsFamily detect(final String osName) {
            final String lower = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
            if (lower.contains("mac") || lower.contains("darwin")) return MACOS;
            if (lower.contains("win")) return WINDOWS;
            if (lower.contains("linux")) return LINUX;
            return OTHER;
        }
    }

    /**
     * Permission-aware OS sandbox policy for a single Python worker process.
     *
     * @param declaredPermissions declared plugin or script permissions
     * @param extraWriteRoots additional writable directories (such as per-plugin {@code PluginPaths} roots)
     * @param readOnlyProtectedRoots directories explicitly protected from writes even when
     *     {@code turboism.file.write} is declared (such as plugin install and vendor directories)
     */
    record SandboxPolicy(
            Set<String> declaredPermissions, List<Path> extraWriteRoots, List<Path> readOnlyProtectedRoots) {
        static final SandboxPolicy LEAST_PRIVILEGE = new SandboxPolicy(Set.of(), List.of(), List.of());

        SandboxPolicy(final Set<String> declaredPermissions, final List<Path> extraWriteRoots) {
            this(declaredPermissions, extraWriteRoots, List.of());
        }

        SandboxPolicy {
            declaredPermissions = declaredPermissions == null ? Set.of() : Set.copyOf(declaredPermissions);
            extraWriteRoots = normalizePaths(extraWriteRoots);
            readOnlyProtectedRoots = normalizePaths(readOnlyProtectedRoots);
        }

        private static List<Path> normalizePaths(final List<Path> paths) {
            if (paths == null || paths.isEmpty()) {
                return List.of();
            }
            final LinkedHashSet<Path> normalized = new LinkedHashSet<>();
            for (Path p : paths) {
                if (p != null) {
                    normalized.add(p.toAbsolutePath().normalize());
                }
            }
            return List.copyOf(normalized);
        }

        boolean allowNetworkFetch() {
            return declaredPermissions.contains(PERM_NETWORK_FETCH);
        }

        boolean allowFileWrite() {
            return declaredPermissions.contains(PERM_FILE_WRITE);
        }

        boolean allowProcessRun() {
            return declaredPermissions.contains(PERM_PROCESS_RUN);
        }

        boolean hasElevatedOsPermissions() {
            return allowNetworkFetch() || allowFileWrite() || allowProcessRun() || !extraWriteRoots.isEmpty();
        }

        String serializeOsPermissions() {
            final List<String> elevated = new ArrayList<>(3);
            if (allowFileWrite()) elevated.add(PERM_FILE_WRITE);
            if (allowNetworkFetch()) elevated.add(PERM_NETWORK_FETCH);
            if (allowProcessRun()) elevated.add(PERM_PROCESS_RUN);
            return String.join(",", elevated);
        }
    }

    record PreparedLaunch(
            List<String> command,
            Map<String, String> environment,
            String backend,
            boolean osConfined,
            Path seatbeltProfile) {
        PreparedLaunch(
                final List<String> command,
                final Map<String, String> environment,
                final String backend,
                final boolean osConfined) {
            this(command, environment, backend, osConfined, null);
        }
    }

    private PythonWorkerSandbox() {}

    static PreparedLaunch prepare(
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepare(
                OsFamily.current(),
                pythonExecutable,
                workspace,
                sdkDir,
                unixSocketDir,
                null,
                null,
                endpointUri,
                failClosed,
                SandboxPolicy.LEAST_PRIVILEGE,
                diagnostics);
    }

    static PreparedLaunch prepare(
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final boolean failClosed,
            final SandboxPolicy policy,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepare(
                OsFamily.current(),
                pythonExecutable,
                workspace,
                sdkDir,
                unixSocketDir,
                null,
                null,
                endpointUri,
                failClosed,
                policy,
                diagnostics);
    }

    static PreparedLaunch prepare(
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final Path profileDir,
            final String endpointUri,
            final boolean failClosed,
            final SandboxPolicy policy,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepare(
                OsFamily.current(),
                pythonExecutable,
                workspace,
                sdkDir,
                unixSocketDir,
                workersRoot,
                profileDir,
                endpointUri,
                failClosed,
                policy,
                diagnostics);
    }

    static PreparedLaunch prepare(
            final OsFamily os,
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepare(
                os,
                pythonExecutable,
                workspace,
                sdkDir,
                unixSocketDir,
                null,
                null,
                endpointUri,
                failClosed,
                SandboxPolicy.LEAST_PRIVILEGE,
                diagnostics);
    }

    static PreparedLaunch prepare(
            final OsFamily os,
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final boolean failClosed,
            final SandboxPolicy policy,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepare(
                os,
                pythonExecutable,
                workspace,
                sdkDir,
                unixSocketDir,
                null,
                null,
                endpointUri,
                failClosed,
                policy,
                diagnostics);
    }

    static PreparedLaunch prepare(
            final OsFamily os,
            final Path pythonExecutable,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final Path profileDir,
            final String endpointUri,
            final boolean failClosed,
            final SandboxPolicy policy,
            final Consumer<String> diagnostics)
            throws IOException {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(pythonExecutable, "pythonExecutable");
        Objects.requireNonNull(workspace, "workspace");
        Objects.requireNonNull(sdkDir, "sdkDir");
        Objects.requireNonNull(endpointUri, "endpointUri");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final SandboxPolicy effectivePolicy = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;

        final List<String> baseCommand =
                List.of(pythonExecutable.toString(), "-u", "-m", "turboism._runtime", endpointUri);
        final LinkedHashSet<Path> writeRoots = new LinkedHashSet<>();
        writeRoots.add(workspace.toAbsolutePath().normalize());
        if (unixSocketDir != null) {
            writeRoots.add(unixSocketDir.toAbsolutePath().normalize());
        }
        writeRoots.addAll(effectivePolicy.extraWriteRoots());

        final LinkedHashSet<Path> readOnlyRoots = new LinkedHashSet<>();
        readOnlyRoots.add(sdkDir.toAbsolutePath().normalize());
        readOnlyRoots.addAll(effectivePolicy.readOnlyProtectedRoots());

        final Map<String, String> env = new LinkedHashMap<>();
        env.put(ENV_SANDBOX_MODE, "enforced");
        env.put(ENV_ALLOWED_WRITE_ROOTS, joinPaths(List.copyOf(writeRoots)));
        env.put(ENV_READ_ONLY_ROOTS, joinPaths(List.copyOf(readOnlyRoots)));
        env.put(ENV_SANDBOX_FAIL_CLOSED, failClosed ? "1" : "0");
        env.put(ENV_SANDBOX_PERMISSIONS, effectivePolicy.serializeOsPermissions());
        if (workersRoot != null) {
            env.put(ENV_WORKERS_ROOT, workersRoot.toAbsolutePath().normalize().toString());
        }

        return switch (os) {
            case MACOS ->
                prepareMacOs(
                        pythonExecutable,
                        baseCommand,
                        env,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        profileDir,
                        effectivePolicy,
                        failClosed,
                        diagnostics);
            case LINUX ->
                prepareLinux(
                        baseCommand,
                        env,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effectivePolicy,
                        failClosed,
                        isLinuxLandlockListed(),
                        isLinuxLandlockNetworkSupported(),
                        findUsableBwrap(),
                        diagnostics);
            case WINDOWS -> prepareWindows(baseCommand, env, workspace, failClosed, diagnostics);
            case OTHER ->
                handleUnavailable(
                        baseCommand, env, "Unsupported OS for native worker sandbox", failClosed, diagnostics);
        };
    }

    private static PreparedLaunch prepareMacOs(
            final Path pythonExecutable,
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final Path profileDir,
            final SandboxPolicy policy,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        if (!Files.isExecutable(MACOS_SANDBOX_EXEC)) {
            return handleUnavailable(
                    baseCommand, env, "macOS sandbox-exec binary is unavailable", failClosed, diagnostics);
        }
        final Path resolvedProfileDir = resolveProfileDirectory(workspace, profileDir);
        final Path profile = writeMacOsSeatbeltProfile(
                resolvedProfileDir, workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable);
        final List<String> wrapped = new ArrayList<>();
        wrapped.add(MACOS_SANDBOX_EXEC.toString());
        wrapped.add("-f");
        wrapped.add(profile.toAbsolutePath().normalize().toString());
        wrapped.addAll(baseCommand);
        env.put(ENV_OS_SANDBOX_BACKEND, "macos-seatbelt");
        return new PreparedLaunch(List.copyOf(wrapped), Map.copyOf(env), "macos-seatbelt", true, profile);
    }

    static Path resolveProfileDirectory(final Path workspace, final Path explicitProfileDir) {
        final Path normalizedWorkspace = workspace.toAbsolutePath().normalize();
        if (explicitProfileDir != null) {
            final Path normalizedProfileDir =
                    explicitProfileDir.toAbsolutePath().normalize();
            if (!normalizedProfileDir.startsWith(normalizedWorkspace)) {
                return normalizedProfileDir;
            }
        }
        final Path parent = normalizedWorkspace.getParent();
        if (parent != null) {
            return parent.resolve("sandbox-profiles").toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("java.io.tmpdir", "/tmp"))
                .resolve("turboism-sandbox-profiles")
                .toAbsolutePath()
                .normalize();
    }

    static Path writeMacOsSeatbeltProfile(
            final Path profileDir,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final SandboxPolicy policy,
            final Path pythonExecutable)
            throws IOException {
        final Path normalizedWorkspace = workspace.toAbsolutePath().normalize();
        final Path normalizedProfileDir = profileDir.toAbsolutePath().normalize();
        if (normalizedProfileDir.startsWith(normalizedWorkspace)) {
            throw new IOException("Seatbelt profile directory must be outside worker write root: " + profileDir);
        }
        Files.createDirectories(normalizedProfileDir);
        final Path profile = normalizedProfileDir.resolve("worker-sandbox-" + UUID.randomUUID() + ".sb");
        Files.writeString(
                profile,
                buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable),
                StandardCharsets.UTF_8);
        return profile;
    }

    static void registerProfileCleanupOnExit(final Process process, final Path seatbeltProfile) {
        if (process == null || seatbeltProfile == null) {
            return;
        }
        process.onExit().whenComplete((ignoredProc, ignoredErr) -> deleteProfileQuietly(seatbeltProfile));
    }

    static void deleteProfileQuietly(final Path seatbeltProfile) {
        if (seatbeltProfile == null) {
            return;
        }
        try {
            Files.deleteIfExists(seatbeltProfile);
        } catch (IOException ignored) {
            // Best-effort profile cleanup
        }
    }

    static String buildMacOsSeatbeltProfile(final Path workspace, final Path sdkDir, final Path unixSocketDir) {
        return buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir, null, SandboxPolicy.LEAST_PRIVILEGE, null);
    }

    static String buildMacOsSeatbeltProfile(
            final Path workspace, final Path sdkDir, final Path unixSocketDir, final SandboxPolicy policy) {
        return buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir, null, policy, null);
    }

    static String buildMacOsSeatbeltProfile(
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final SandboxPolicy policy,
            final Path pythonExecutable) {
        final SandboxPolicy effective = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;
        final Path normalizedWorkspace = workspace.toAbsolutePath().normalize();
        final Path normalizedSdkDir = sdkDir.toAbsolutePath().normalize();
        final StringBuilder sb = new StringBuilder();
        sb.append("(version 1)\n");
        sb.append("(allow default)\n");
        if (effective.allowFileWrite()) {
            sb.append("(allow file-write*)\n");
        } else {
            // Deny arbitrary filesystem writes outside the per-worker directory, IPC socket dir,
            // declared extraWriteRoots, and /dev/null.
            sb.append("(deny file-write*)\n");
            final LinkedHashSet<Path> allowedDirs = new LinkedHashSet<>();
            allowedDirs.add(normalizedWorkspace);
            if (unixSocketDir != null) {
                allowedDirs.add(unixSocketDir.toAbsolutePath().normalize());
            }
            allowedDirs.addAll(effective.extraWriteRoots());
            for (Path dir : allowedDirs) {
                sb.append("(allow file-write* (subpath \"")
                        .append(escapeSeatbeltPath(dir))
                        .append("\"))\n");
            }
            sb.append("(allow file-write* (literal \"/dev/null\"))\n");
        }
        // Explicitly deny writes to the host-owned SDK package and protected plugin/vendor roots
        // even if turboism.file.write is declared.
        final LinkedHashSet<Path> readOnlyDirs = new LinkedHashSet<>();
        addNormalizedAndRealPath(readOnlyDirs, normalizedSdkDir);
        for (Path protectedRoot : effective.readOnlyProtectedRoots()) {
            addNormalizedAndRealPath(readOnlyDirs, protectedRoot);
        }
        for (Path dir : readOnlyDirs) {
            sb.append("(deny file-write* (subpath \"")
                    .append(escapeSeatbeltPath(dir))
                    .append("\"))\n");
        }
        // Ensure SDK directory remains readable.
        sb.append("(allow file-read* (subpath \"")
                .append(escapeSeatbeltPath(normalizedSdkDir))
                .append("\"))\n");
        if (workersRoot != null) {
            final Path normalizedWorkersRoot = workersRoot.toAbsolutePath().normalize();
            // Prevent reading sibling workers' SharedMemoryArena backing files while allowing own dir.
            sb.append("(deny file-read* (subpath \"")
                    .append(escapeSeatbeltPath(normalizedWorkersRoot))
                    .append("\"))\n");
            sb.append("(allow file-read* (subpath \"")
                    .append(escapeSeatbeltPath(normalizedWorkspace))
                    .append("\"))\n");
        }
        if (effective.allowNetworkFetch()) {
            sb.append("(allow network-outbound)\n");
        } else {
            // Deny outbound network except loopback/unix IPC.
            sb.append("(deny network-outbound)\n");
            sb.append("(allow network-outbound (local unix-socket))\n");
            sb.append("(allow network-outbound (remote ip \"localhost:*\"))\n");
        }
        if (!effective.allowProcessRun()) {
            sb.append("(deny process-fork)\n");
            sb.append("(deny process-exec)\n");
            if (pythonExecutable != null) {
                final LinkedHashSet<Path> execLiterals = new LinkedHashSet<>();
                final Path normalizedPython = pythonExecutable.toAbsolutePath().normalize();
                execLiterals.add(normalizedPython);
                try {
                    execLiterals.add(normalizedPython.toRealPath());
                } catch (IOException ignored) {
                    // Best-effort symlink resolution when path does not exist on non-macOS test hosts
                }
                for (Path literal : execLiterals) {
                    sb.append("(allow process-exec (literal \"")
                            .append(escapeSeatbeltPath(literal))
                            .append("\"))\n");
                }
            }
        }
        return sb.toString();
    }

    static PreparedLaunch prepareLinux(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final SandboxPolicy policy,
            final boolean failClosed,
            final boolean landlockListed,
            final boolean landlockSupportsNetwork,
            final Optional<Path> bwrap,
            final Consumer<String> diagnostics)
            throws IOException {
        return prepareLinux(
                baseCommand,
                env,
                workspace,
                sdkDir,
                unixSocketDir,
                null,
                endpointUri,
                policy,
                failClosed,
                landlockListed,
                landlockSupportsNetwork,
                bwrap,
                diagnostics);
    }

    static PreparedLaunch prepareLinux(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final String endpointUri,
            final SandboxPolicy policy,
            final boolean failClosed,
            final boolean landlockListed,
            final boolean landlockSupportsNetwork,
            final Optional<Path> bwrap,
            final Consumer<String> diagnostics)
            throws IOException {
        final SandboxPolicy effective = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;
        final boolean loopbackTcp = isLoopbackTcpEndpoint(endpointUri);
        final boolean networkIsolationRequired = !effective.allowNetworkFetch();

        if (!networkIsolationRequired) {
            if (bwrap.isPresent()) {
                final List<String> wrapped = buildLinuxBwrapCommand(
                        bwrap.get(),
                        baseCommand,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effective);
                env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
                return new PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
            }
            if (landlockListed) {
                env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
            }
            return handleUnavailable(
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
                env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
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
                final List<String> wrapped = buildLinuxBwrapCommand(
                        bwrap.get(),
                        baseCommand,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effective);
                env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
                return new PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", false);
            }
            if (landlockListed) {
                env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
                return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", false);
            }
            env.put(ENV_OS_SANDBOX_BACKEND, "audit-hook-only");
            return new PreparedLaunch(baseCommand, Map.copyOf(env), "audit-hook-only", false);
        }

        // Unix domain socket IPC with network isolation required: prefer bwrap mount+net namespace
        // isolation so sibling workers are hidden and read-only roots are kernel-mounted read-only.
        if (bwrap.isPresent()) {
            final List<String> wrapped = buildLinuxBwrapCommand(
                    bwrap.get(), baseCommand, workspace, sdkDir, unixSocketDir, workersRoot, endpointUri, effective);
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
            return new PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
        }
        if (landlockListed && landlockSupportsNetwork) {
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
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
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", false);
        }
        return handleUnavailable(
                baseCommand,
                env,
                "Linux Landlock LSM and bubblewrap (bwrap) are unavailable on this kernel/environment",
                failClosed,
                diagnostics);
    }

    static List<String> buildLinuxBwrapCommand(
            final Path bwrapExecutable,
            final List<String> baseCommand,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final String endpointUri,
            final SandboxPolicy policy) {
        return buildLinuxBwrapCommand(
                bwrapExecutable, baseCommand, workspace, sdkDir, unixSocketDir, null, endpointUri, policy);
    }

    static List<String> buildLinuxBwrapCommand(
            final Path bwrapExecutable,
            final List<String> baseCommand,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final String endpointUri,
            final SandboxPolicy policy) {
        final SandboxPolicy effective = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;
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

    static PreparedLaunch prepareWindows(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        final boolean aclRestricted = applyOwnerOnlyWindowsAcl(workspace);
        final String reason = aclRestricted
                ? "Windows AppContainer/Restricted Token OS filesystem and network confinement is unavailable"
                : "Windows AppContainer/Restricted Token confinement and workspace ACL restriction are unavailable";
        diagnostics.accept("SECURITY WARNING: Python worker OS sandbox incomplete on Windows (" + reason
                + "); enforcing host-owned Job Object, owner-only ACLs, and PEP 578 audit hook"
                + (failClosed ? " — aborting due to fail-closed policy." : " and reporting osConfined=false."));
        if (failClosed) {
            throw new IOException(
                    "Python worker OS sandbox unavailable (" + reason + ") and fail-closed policy is enabled");
        }
        final String backend = aclRestricted ? "windows-job-acl" : "audit-hook-only";
        env.put(ENV_OS_SANDBOX_BACKEND, backend);
        return new PreparedLaunch(baseCommand, Map.copyOf(env), backend, false);
    }

    private static PreparedLaunch handleUnavailable(
            final List<String> baseCommand,
            final Map<String, String> env,
            final String reason,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        diagnostics.accept("SECURITY WARNING: Python worker OS sandbox unavailable (" + reason
                + "); enforcing PEP 578 audit hook"
                + (failClosed ? " — aborting due to fail-closed policy." : "."));
        if (failClosed) {
            throw new IOException(
                    "Python worker OS sandbox unavailable (" + reason + ") and fail-closed policy is enabled");
        }
        env.put(ENV_OS_SANDBOX_BACKEND, "audit-hook-only");
        return new PreparedLaunch(baseCommand, Map.copyOf(env), "audit-hook-only", false);
    }

    private static boolean isLinuxLandlockListed() {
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
    private static boolean isLinuxLandlockNetworkSupported() {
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

    private static Optional<Path> findUsableBwrap() {
        final Optional<Path> candidate = findExecutableOnPath(BWRAP_BINARY_NAME);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        final Path executable = candidate.get();
        final boolean usable = BWRAP_USABILITY_CACHE.computeIfAbsent(executable, PythonWorkerSandbox::probeBwrapUsable);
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

    private static boolean applyOwnerOnlyWindowsAcl(final Path workspace) {
        try {
            final AclFileAttributeView aclView = Files.getFileAttributeView(workspace, AclFileAttributeView.class);
            if (aclView == null) return false;
            final UserPrincipal owner = Files.getOwner(workspace);
            if (owner == null) return false;
            final AclEntry ownerEntry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                    .build();
            aclView.setAcl(List.of(ownerEntry));
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static void addNormalizedAndRealPath(final LinkedHashSet<Path> target, final Path path) {
        final Path normalized = path.toAbsolutePath().normalize();
        target.add(normalized);
        try {
            target.add(normalized.toRealPath());
        } catch (IOException ignored) {
            // Best-effort symlink resolution when path does not exist on non-macOS test hosts
        }
    }

    private static String escapeSeatbeltPath(final Path path) {
        return path.toAbsolutePath()
                .normalize()
                .toString()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    private static String joinPaths(final List<Path> paths) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < paths.size(); i++) {
            if (i > 0) sb.append(File.pathSeparator);
            sb.append(paths.get(i).toAbsolutePath().normalize());
        }
        return sb.toString();
    }
}
