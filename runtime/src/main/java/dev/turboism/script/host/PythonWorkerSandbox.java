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
import java.util.function.Consumer;

/**
 * Configures layered OS-level confinement and PEP 578 audit-hook policy for the companion CPython
 * worker process launched by {@link PythonHostManager}.
 *
 * <p>Platform strategies:
 * <ul>
 *   <li>macOS: wraps worker launch in {@code /usr/bin/sandbox-exec} with a generated Seatbelt SBPL
 *       profile confining filesystem writes to the worker workspace, IPC socket directory, and any
 *       declared {@code plugin_write_root} unless {@code turboism.file.write} is declared, and
 *       blocking external outbound network access unless {@code turboism.network.fetch} is
 *       declared.</li>
 *   <li>Linux: enforces kernel Landlock + {@code PR_SET_NO_NEW_PRIVS} in {@code turboism._runtime}
 *       bootstrap or wraps with {@code bwrap} (binding {@code plugin_write_root} read-write,
 *       granting writable mounts for {@code turboism.file.write}, and omitting {@code --unshare-net}
 *       when {@code turboism.network.fetch} is declared or IPC uses loopback TCP). When Landlock
 *       ABI is older than v4 (no TCP restriction) and network isolation is required, prefers
 *       {@code bwrap} if installed or logs an explicit security warning.</li>
 *   <li>Windows: restricts workspace ACLs to the current user via {@link AclFileAttributeView} and
 *       enforces a Win32 Job Object ({@code JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE} and
 *       {@code JOB_OBJECT_LIMIT_ACTIVE_PROCESS=1} unless {@code turboism.process.run} is declared)
 *       during worker bootstrap. Note: Windows Job Objects restrict child processes and process-tree
 *       lifetimes, not arbitrary same-user filesystem writes; owner-only workspace ACLs and the
 *       hardened PEP 578 audit hook (including {@code ctypes.dlopen}/{@code ctypes.dlsym} blocking)
 *       remain active for filesystem and native-escape defense-in-depth.</li>
 * </ul>
 */
final class PythonWorkerSandbox {

    static final String ENV_SANDBOX_MODE = "TURBOISM_PYTHON_SANDBOX_MODE";
    static final String ENV_ALLOWED_WRITE_ROOTS = "TURBOISM_PYTHON_ALLOWED_WRITE_ROOTS";
    static final String ENV_OS_SANDBOX_BACKEND = "TURBOISM_PYTHON_OS_SANDBOX";
    static final String ENV_SANDBOX_FAIL_CLOSED = "TURBOISM_PYTHON_SANDBOX_FAIL_CLOSED";
    static final String ENV_SANDBOX_PERMISSIONS = "TURBOISM_PYTHON_SANDBOX_PERMISSIONS";

    static final String PERM_FILE_WRITE = "turboism.file.write";
    static final String PERM_NETWORK_FETCH = "turboism.network.fetch";
    static final String PERM_PROCESS_RUN = "turboism.process.run";

    private static final Path MACOS_SANDBOX_EXEC = Path.of("/usr/bin/sandbox-exec");
    private static final Path LINUX_LANDLOCK_LSM_LIST = Path.of("/sys/kernel/security/lsm");
    private static final Path LINUX_KERNEL_OSRELEASE = Path.of("/proc/sys/kernel/osrelease");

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
     * @param extraWriteRoots additional writable directories (such as {@code plugin_write_root})
     */
    record SandboxPolicy(Set<String> declaredPermissions, List<Path> extraWriteRoots) {
        static final SandboxPolicy LEAST_PRIVILEGE = new SandboxPolicy(Set.of(), List.of());

        SandboxPolicy {
            declaredPermissions = declaredPermissions == null ? Set.of() : Set.copyOf(declaredPermissions);
            if (extraWriteRoots == null || extraWriteRoots.isEmpty()) {
                extraWriteRoots = List.of();
            } else {
                final LinkedHashSet<Path> normalized = new LinkedHashSet<>();
                for (Path p : extraWriteRoots) {
                    if (p != null) {
                        normalized.add(p.toAbsolutePath().normalize());
                    }
                }
                extraWriteRoots = List.copyOf(normalized);
            }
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

    record PreparedLaunch(List<String> command, Map<String, String> environment, String backend, boolean osConfined) {}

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

        final Map<String, String> env = new LinkedHashMap<>();
        env.put(ENV_SANDBOX_MODE, "enforced");
        env.put(ENV_ALLOWED_WRITE_ROOTS, joinPaths(List.copyOf(writeRoots)));
        env.put(ENV_SANDBOX_FAIL_CLOSED, failClosed ? "1" : "0");
        env.put(ENV_SANDBOX_PERMISSIONS, effectivePolicy.serializeOsPermissions());

        return switch (os) {
            case MACOS ->
                prepareMacOs(
                        baseCommand, env, workspace, sdkDir, unixSocketDir, effectivePolicy, failClosed, diagnostics);
            case LINUX ->
                prepareLinux(
                        baseCommand,
                        env,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        endpointUri,
                        effectivePolicy,
                        failClosed,
                        isLinuxLandlockListed(),
                        isLinuxLandlockNetworkSupported(),
                        findExecutableOnPath("bwrap"),
                        diagnostics);
            case WINDOWS -> prepareWindows(baseCommand, env, workspace, failClosed, diagnostics);
            case OTHER ->
                handleUnavailable(
                        baseCommand, env, "Unsupported OS for native worker sandbox", failClosed, diagnostics);
        };
    }

    private static PreparedLaunch prepareMacOs(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final SandboxPolicy policy,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        if (!Files.isExecutable(MACOS_SANDBOX_EXEC)) {
            return handleUnavailable(
                    baseCommand, env, "macOS sandbox-exec binary is unavailable", failClosed, diagnostics);
        }
        final Path profile = workspace.resolve("worker-sandbox-" + UUID.randomUUID() + ".sb");
        Files.writeString(
                profile, buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir, policy), StandardCharsets.UTF_8);
        final List<String> wrapped = new ArrayList<>();
        wrapped.add(MACOS_SANDBOX_EXEC.toString());
        wrapped.add("-f");
        wrapped.add(profile.toAbsolutePath().normalize().toString());
        wrapped.addAll(baseCommand);
        env.put(ENV_OS_SANDBOX_BACKEND, "macos-seatbelt");
        return new PreparedLaunch(List.copyOf(wrapped), Map.copyOf(env), "macos-seatbelt", true);
    }

    static String buildMacOsSeatbeltProfile(final Path workspace, final Path sdkDir, final Path unixSocketDir) {
        return buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir, SandboxPolicy.LEAST_PRIVILEGE);
    }

    static String buildMacOsSeatbeltProfile(
            final Path workspace, final Path sdkDir, final Path unixSocketDir, final SandboxPolicy policy) {
        final SandboxPolicy effective = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;
        final StringBuilder sb = new StringBuilder();
        sb.append("(version 1)\n");
        sb.append("(allow default)\n");
        if (effective.allowFileWrite()) {
            sb.append("(allow file-write*)\n");
        } else {
            // Deny arbitrary filesystem writes outside workspace, IPC socket dir, plugin_write_root, and /dev/null
            sb.append("(deny file-write*)\n");
            final LinkedHashSet<Path> allowedDirs = new LinkedHashSet<>();
            allowedDirs.add(workspace.toAbsolutePath().normalize());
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
        // Ensure SDK directory remains readable
        sb.append("(allow file-read* (subpath \"")
                .append(escapeSeatbeltPath(sdkDir))
                .append("\"))\n");
        if (effective.allowNetworkFetch()) {
            sb.append("(allow network-outbound)\n");
        } else {
            // Deny outbound network except loopback/unix IPC
            sb.append("(deny network-outbound)\n");
            sb.append("(allow network-outbound (local unix-socket))\n");
            sb.append("(allow network-outbound (remote ip \"localhost:*\"))\n");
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
        final SandboxPolicy effective = policy == null ? SandboxPolicy.LEAST_PRIVILEGE : policy;
        final boolean networkIsolationRequired = !effective.allowNetworkFetch() && !isLoopbackTcpEndpoint(endpointUri);

        if (landlockListed) {
            if (networkIsolationRequired && !landlockSupportsNetwork) {
                if (bwrap.isPresent()) {
                    final List<String> wrapped = buildLinuxBwrapCommand(
                            bwrap.get(), baseCommand, workspace, sdkDir, unixSocketDir, endpointUri, effective);
                    env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
                    return new PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
                }
                diagnostics.accept(
                        "SECURITY WARNING: Linux Landlock ABI < v4 does not restrict TCP connections and bwrap is unavailable; "
                                + "enforcing Landlock filesystem confinement with PEP 578 audit hook for network isolation.");
            }
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
        }
        if (bwrap.isPresent()) {
            final List<String> wrapped = buildLinuxBwrapCommand(
                    bwrap.get(), baseCommand, workspace, sdkDir, unixSocketDir, endpointUri, effective);
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
            return new PreparedLaunch(wrapped, Map.copyOf(env), "linux-bwrap", true);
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
        }
        final String sdkStr = sdkDir.toAbsolutePath().normalize().toString();
        wrapped.add("--ro-bind");
        wrapped.add(sdkStr);
        wrapped.add(sdkStr);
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

    private static PreparedLaunch prepareWindows(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        final boolean aclRestricted = applyOwnerOnlyWindowsAcl(workspace);
        if (!aclRestricted) {
            return handleUnavailable(
                    baseCommand,
                    env,
                    "Windows workspace ACL restriction could not be applied",
                    failClosed,
                    diagnostics);
        }
        // Windows Job Object enforcement is applied inside turboism._runtime during worker startup
        // and verified in the HELLO handshake; fail-closed aborts startup if Job Object setup fails.
        env.put(ENV_OS_SANDBOX_BACKEND, "windows-job-acl");
        return new PreparedLaunch(baseCommand, Map.copyOf(env), "windows-job-acl", true);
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
