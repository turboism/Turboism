package dev.turboism.script.host;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Package-private collaborator for macOS Seatbelt ({@code /usr/bin/sandbox-exec}) worker
 * confinement and SBPL profile lifecycle management.
 */
final class MacOsSeatbeltSandbox {

    private static final Path MACOS_SANDBOX_EXEC = Path.of("/usr/bin/sandbox-exec");

    private MacOsSeatbeltSandbox() {}

    static PythonWorkerSandbox.PreparedLaunch prepare(
            final Path pythonExecutable,
            final List<String> baseCommand,
            final Map<String, String> env,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final Path profileDir,
            final PythonWorkerSandbox.SandboxPolicy policy,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        if (!Files.isExecutable(MACOS_SANDBOX_EXEC)) {
            return PythonWorkerSandbox.handleUnavailable(
                    baseCommand, env, "macOS sandbox-exec binary is unavailable", failClosed, diagnostics);
        }
        final Path resolvedProfileDir = resolveProfileDirectory(workspace, profileDir);
        final Path profile = writeProfile(
                resolvedProfileDir, workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable);
        final List<String> wrapped = new ArrayList<>();
        wrapped.add(MACOS_SANDBOX_EXEC.toString());
        wrapped.add("-f");
        wrapped.add(profile.toAbsolutePath().normalize().toString());
        wrapped.addAll(baseCommand);
        env.put(PythonWorkerSandbox.ENV_OS_SANDBOX_BACKEND, "macos-seatbelt");
        return new PythonWorkerSandbox.PreparedLaunch(
                List.copyOf(wrapped), Map.copyOf(env), "macos-seatbelt", true, profile);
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

    static Path writeProfile(
            final Path profileDir,
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final PythonWorkerSandbox.SandboxPolicy policy,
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
                buildProfile(workspace, sdkDir, unixSocketDir, workersRoot, policy, pythonExecutable),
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

    static String buildProfile(
            final Path workspace,
            final Path sdkDir,
            final Path unixSocketDir,
            final Path workersRoot,
            final PythonWorkerSandbox.SandboxPolicy policy,
            final Path pythonExecutable) {
        final PythonWorkerSandbox.SandboxPolicy effective =
                policy == null ? PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE : policy;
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
}
