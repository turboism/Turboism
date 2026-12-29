package dev.turboism.script.host;

import java.io.File;
import java.io.IOException;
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
                MacOsSeatbeltSandbox.prepare(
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
                LinuxWorkerSandbox.prepare(
                        baseCommand,
                        env,
                        workspace,
                        sdkDir,
                        unixSocketDir,
                        workersRoot,
                        endpointUri,
                        effectivePolicy,
                        failClosed,
                        LinuxWorkerSandbox.isLandlockListed(),
                        LinuxWorkerSandbox.isLandlockNetworkSupported(),
                        LinuxWorkerSandbox.findUsableBwrap(),
                        diagnostics);
            case WINDOWS -> prepareWindows(baseCommand, env, workspace, failClosed, diagnostics);
            case OTHER ->
                handleUnavailable(
                        baseCommand, env, "Unsupported OS for native worker sandbox", failClosed, diagnostics);
        };
    }

    static Path resolveProfileDirectory(final Path workspace, final Path explicitProfileDir) {
        return MacOsSeatbeltSandbox.resolveProfileDirectory(workspace, explicitProfileDir);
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
        return MacOsSeatbeltSandbox.writeProfile(
                profileDir, workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable);
    }

    static void registerProfileCleanupOnExit(final Process process, final Path seatbeltProfile) {
        MacOsSeatbeltSandbox.registerProfileCleanupOnExit(process, seatbeltProfile);
    }

    static void deleteProfileQuietly(final Path seatbeltProfile) {
        MacOsSeatbeltSandbox.deleteProfileQuietly(seatbeltProfile);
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
        return MacOsSeatbeltSandbox.buildProfile(
                workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable);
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
        return LinuxWorkerSandbox.prepare(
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
        return LinuxWorkerSandbox.prepare(
                baseCommand,
                env,
                workspace,
                sdkDir,
                unixSocketDir,
                workersRoot,
                endpointUri,
                policy,
                failClosed,
                landlockListed,
                landlockSupportsNetwork,
                bwrap,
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
        return LinuxWorkerSandbox.buildBwrapCommand(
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
        return LinuxWorkerSandbox.buildBwrapCommand(
                bwrapExecutable, baseCommand, workspace, sdkDir, unixSocketDir, workersRoot, endpointUri, policy);
    }

    static boolean isLoopbackTcpEndpoint(final String endpointUri) {
        return LinuxWorkerSandbox.isLoopbackTcpEndpoint(endpointUri);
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

    static PreparedLaunch handleUnavailable(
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

    static boolean isKernelAtLeast(final String release, final int minMajor, final int minMinor) {
        return LinuxWorkerSandbox.isKernelAtLeast(release, minMajor, minMinor);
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

    private static String joinPaths(final List<Path> paths) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < paths.size(); i++) {
            if (i > 0) sb.append(File.pathSeparator);
            sb.append(paths.get(i).toAbsolutePath().normalize());
        }
        return sb.toString();
    }
}
