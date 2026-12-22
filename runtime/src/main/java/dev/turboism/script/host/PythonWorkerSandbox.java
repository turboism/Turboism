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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Configures layered OS-level confinement and PEP 578 audit-hook policy for the companion CPython
 * worker process launched by {@link PythonHostManager}.
 *
 * <p>Platform strategies:
 * <ul>
 *   <li>macOS: wraps worker launch in {@code /usr/bin/sandbox-exec} with a generated Seatbelt SBPL
 *       profile confining filesystem writes to the worker workspace and IPC socket directory.</li>
 *   <li>Linux: wraps with {@code bwrap} when available or enables kernel Landlock + {@code
 *       PR_SET_NO_NEW_PRIVS} confinement in {@code turboism._runtime} bootstrap; checks kernel
 *       availability and logs an explicit security warning (or fails closed when configured) if
 *       neither OS primitive is available.</li>
 *   <li>Windows: restricts workspace ACLs to the current user via {@link AclFileAttributeView} and
 *       enables in-process Job Object / audit-hook confinement during worker bootstrap.</li>
 * </ul>
 */
final class PythonWorkerSandbox {

    static final String ENV_SANDBOX_MODE = "TURBOISM_PYTHON_SANDBOX_MODE";
    static final String ENV_ALLOWED_WRITE_ROOTS = "TURBOISM_PYTHON_ALLOWED_WRITE_ROOTS";
    static final String ENV_OS_SANDBOX_BACKEND = "TURBOISM_PYTHON_OS_SANDBOX";
    static final String ENV_SANDBOX_FAIL_CLOSED = "TURBOISM_PYTHON_SANDBOX_FAIL_CLOSED";

    private static final Path MACOS_SANDBOX_EXEC = Path.of("/usr/bin/sandbox-exec");
    private static final Path LINUX_LANDLOCK_LSM_LIST = Path.of("/sys/kernel/security/lsm");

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
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(pythonExecutable, "pythonExecutable");
        Objects.requireNonNull(workspace, "workspace");
        Objects.requireNonNull(sdkDir, "sdkDir");
        Objects.requireNonNull(endpointUri, "endpointUri");
        Objects.requireNonNull(diagnostics, "diagnostics");

        final List<String> baseCommand =
                List.of(pythonExecutable.toString(), "-u", "-m", "turboism._runtime", endpointUri);
        final List<Path> writeRoots = new ArrayList<>();
        writeRoots.add(workspace.toAbsolutePath().normalize());
        if (unixSocketDir != null) {
            writeRoots.add(unixSocketDir.toAbsolutePath().normalize());
        }

        final Map<String, String> env = new LinkedHashMap<>();
        env.put(ENV_SANDBOX_MODE, "enforced");
        env.put(ENV_ALLOWED_WRITE_ROOTS, joinPaths(writeRoots));
        env.put(ENV_SANDBOX_FAIL_CLOSED, failClosed ? "1" : "0");

        return switch (os) {
            case MACOS -> prepareMacOs(baseCommand, env, workspace, sdkDir, unixSocketDir, failClosed, diagnostics);
            case LINUX -> prepareLinux(baseCommand, env, workspace, sdkDir, unixSocketDir, failClosed, diagnostics);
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
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        if (!Files.isExecutable(MACOS_SANDBOX_EXEC)) {
            return handleUnavailable(
                    baseCommand, env, "macOS sandbox-exec binary is unavailable", failClosed, diagnostics);
        }
        final Path profile = workspace.resolve("worker-sandbox.sb");
        Files.writeString(profile, buildMacOsSeatbeltProfile(workspace, sdkDir, unixSocketDir), StandardCharsets.UTF_8);
        final List<String> wrapped = new ArrayList<>();
        wrapped.add(MACOS_SANDBOX_EXEC.toString());
        wrapped.add("-f");
        wrapped.add(profile.toAbsolutePath().normalize().toString());
        wrapped.addAll(baseCommand);
        env.put(ENV_OS_SANDBOX_BACKEND, "macos-seatbelt");
        return new PreparedLaunch(List.copyOf(wrapped), Map.copyOf(env), "macos-seatbelt", true);
    }

    static String buildMacOsSeatbeltProfile(final Path workspace, final Path sdkDir, final Path unixSocketDir) {
        final StringBuilder sb = new StringBuilder();
        sb.append("(version 1)\n");
        sb.append("(allow default)\n");
        // Deny arbitrary filesystem writes outside workspace, IPC socket dir, and /dev/null
        sb.append("(deny file-write*)\n");
        sb.append("(allow file-write* (subpath \"")
                .append(escapeSeatbeltPath(workspace))
                .append("\"))\n");
        if (unixSocketDir != null) {
            sb.append("(allow file-write* (subpath \"")
                    .append(escapeSeatbeltPath(unixSocketDir))
                    .append("\"))\n");
        }
        sb.append("(allow file-write* (literal \"/dev/null\"))\n");
        // Ensure SDK directory remains readable
        sb.append("(allow file-read* (subpath \"")
                .append(escapeSeatbeltPath(sdkDir))
                .append("\"))\n");
        // Deny outbound network except loopback/unix IPC
        sb.append("(deny network-outbound)\n");
        sb.append("(allow network-outbound (local unix-socket))\n");
        sb.append("(allow network-outbound (remote ip \"localhost:*\"))\n");
        return sb.toString();
    }

    private static PreparedLaunch prepareLinux(
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        if (isLinuxLandlockListed()) {
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-landlock");
            return new PreparedLaunch(baseCommand, Map.copyOf(env), "linux-landlock", true);
        }
        final Optional<Path> bwrap = findExecutableOnPath("bwrap");
        if (bwrap.isPresent()) {
            final List<String> wrapped = new ArrayList<>();
            wrapped.add(bwrap.get().toString());
            wrapped.add("--ro-bind");
            wrapped.add("/");
            wrapped.add("/");
            wrapped.add("--dev");
            wrapped.add("/dev");
            wrapped.add("--proc");
            wrapped.add("/proc");
            wrapped.add("--bind");
            wrapped.add(workspace.toAbsolutePath().normalize().toString());
            wrapped.add(workspace.toAbsolutePath().normalize().toString());
            if (unixSocketDir != null) {
                wrapped.add("--bind");
                wrapped.add(unixSocketDir.toAbsolutePath().normalize().toString());
                wrapped.add(unixSocketDir.toAbsolutePath().normalize().toString());
            }
            wrapped.add("--ro-bind");
            wrapped.add(sdkDir.toAbsolutePath().normalize().toString());
            wrapped.add(sdkDir.toAbsolutePath().normalize().toString());
            wrapped.add("--unshare-net");
            wrapped.add("--die-with-parent");
            wrapped.add("--");
            wrapped.addAll(baseCommand);
            env.put(ENV_OS_SANDBOX_BACKEND, "linux-bwrap");
            return new PreparedLaunch(List.copyOf(wrapped), Map.copyOf(env), "linux-bwrap", true);
        }
        return handleUnavailable(
                baseCommand,
                env,
                "Linux Landlock LSM and bubblewrap (bwrap) are unavailable on this kernel/environment",
                failClosed,
                diagnostics);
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
