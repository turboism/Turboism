package dev.turboism.script.host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves the companion CPython interpreter and optional {@code uv} environment manager for the
 * out-of-process Python SDK runtime.
 *
 * <p>Discovery order:
 * <ol>
 *   <li>Explicit {@code -Dturboism.python.executable} system property</li>
 *   <li>Managed portable CPython under {@code <turboism.home>/python/runtime/} (provisioned by {@code uv})</li>
 *   <li>{@code TURBOISM_PYTHON_EXECUTABLE} environment variable</li>
 *   <li>{@code python3} / {@code python} on system {@code PATH} (Python 3.10+)</li>
 * </ol>
 *
 * <p>Symbolic links and Windows reparse points inside confined {@code <turboism.home>/python} paths
 * are rejected fail-closed.</p>
 */
public final class PythonHostConfiguration {

    /** System property toggling the Python script/plugin host ({@code true} by default when resolved). */
    public static final String PROP_ENABLED = "turboism.python.enabled";

    /** System property overriding the CPython executable path. */
    public static final String PROP_EXECUTABLE = "turboism.python.executable";

    /** System property overriding the companion worker startup timeout in milliseconds. */
    public static final String PROP_STARTUP_TIMEOUT_MILLIS = "turboism.python.startupTimeoutMillis";

    /**
     * System property enforcing fail-closed startup when an OS-level sandbox primitive is
     * unavailable on the current host kernel or environment ({@code false} by default).
     */
    public static final String PROP_SANDBOX_FAIL_CLOSED = "turboism.python.sandbox.failClosed";

    /** Environment variable overriding the CPython executable path. */
    public static final String ENV_PYTHON_EXECUTABLE = "TURBOISM_PYTHON_EXECUTABLE";

    private static final Duration DEFAULT_STARTUP_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration MIN_STARTUP_TIMEOUT = Duration.ofMillis(250);
    private static final Duration MAX_STARTUP_TIMEOUT = Duration.ofSeconds(60);

    private final boolean enabled;
    private final Optional<Path> pythonExecutable;
    private final Optional<Path> uvExecutable;
    private final Path pythonWorkspaceRoot;
    private final Duration startupTimeout;
    private final boolean sandboxFailClosed;

    /**
     * Creates an explicit Python host configuration.
     *
     * @param enabled whether Python execution is enabled
     * @param pythonExecutable resolved CPython executable, if available
     * @param uvExecutable resolved {@code uv} binary, if available
     * @param pythonWorkspaceRoot private workspace directory under {@code <turboism.home>/state/runtime/python}
     * @param startupTimeout bounded worker handshake timeout
     */
    public PythonHostConfiguration(
            final boolean enabled,
            final Optional<Path> pythonExecutable,
            final Optional<Path> uvExecutable,
            final Path pythonWorkspaceRoot,
            final Duration startupTimeout) {
        this(enabled, pythonExecutable, uvExecutable, pythonWorkspaceRoot, startupTimeout, false);
    }

    /**
     * Creates an explicit Python host configuration with an explicit OS sandbox fail-closed policy.
     *
     * @param enabled whether Python execution is enabled
     * @param pythonExecutable resolved CPython executable, if available
     * @param uvExecutable resolved {@code uv} binary, if available
     * @param pythonWorkspaceRoot private workspace directory under {@code <turboism.home>/state/runtime/python}
     * @param startupTimeout bounded worker handshake timeout
     * @param sandboxFailClosed whether startup must fail closed when OS-level sandbox primitives are unavailable
     */
    public PythonHostConfiguration(
            final boolean enabled,
            final Optional<Path> pythonExecutable,
            final Optional<Path> uvExecutable,
            final Path pythonWorkspaceRoot,
            final Duration startupTimeout,
            final boolean sandboxFailClosed) {
        this.enabled = enabled;
        this.pythonExecutable = Objects.requireNonNull(pythonExecutable, "pythonExecutable");
        this.uvExecutable = Objects.requireNonNull(uvExecutable, "uvExecutable");
        this.pythonWorkspaceRoot = Objects.requireNonNull(pythonWorkspaceRoot, "pythonWorkspaceRoot")
                .toAbsolutePath()
                .normalize();
        this.startupTimeout = clampTimeout(Objects.requireNonNull(startupTimeout, "startupTimeout"));
        this.sandboxFailClosed = sandboxFailClosed;
    }

    /**
     * Resolves Python host configuration against {@code turboismHome}, system properties, and PATH.
     *
     * @param turboismHome Turboism home directory
     * @return resolved immutable configuration
     */
    public static PythonHostConfiguration resolve(final Path turboismHome) {
        final Path home = Objects.requireNonNull(turboismHome, "turboismHome")
                .toAbsolutePath()
                .normalize();
        final Path workspace = home.resolve("state/runtime/python").normalize();
        final Duration timeout = parseTimeout(System.getProperty(PROP_STARTUP_TIMEOUT_MILLIS));
        final boolean failClosed = Boolean.parseBoolean(
                System.getProperty(PROP_SANDBOX_FAIL_CLOSED, "false").trim());
        final String enabledProp = System.getProperty(PROP_ENABLED);
        if (enabledProp != null && "false".equalsIgnoreCase(enabledProp.trim())) {
            return new PythonHostConfiguration(
                    false, Optional.empty(), Optional.empty(), workspace, timeout, failClosed);
        }
        final Optional<Path> uv = resolveUv(home);
        final Optional<Path> python = resolvePython(home);
        final boolean active = python.isPresent();
        return new PythonHostConfiguration(active, python, uv, workspace, timeout, failClosed);
    }

    /**
     * Returns whether the Python host is enabled and backed by a resolved interpreter.
     *
     * @return {@code true} when ready to spawn worker sessions
     */
    public boolean enabled() {
        return enabled && pythonExecutable.isPresent();
    }

    /**
     * Returns the resolved CPython executable path.
     *
     * @return optional executable path
     */
    public Optional<Path> pythonExecutable() {
        return pythonExecutable;
    }

    /**
     * Returns the resolved {@code uv} environment manager binary, when installed.
     *
     * @return optional {@code uv} binary path
     */
    public Optional<Path> uvExecutable() {
        return uvExecutable;
    }

    /**
     * Returns the private runtime directory used for materialized SDK packages and shared-memory arenas.
     *
     * @return normalized workspace directory
     */
    public Path pythonWorkspaceRoot() {
        return pythonWorkspaceRoot;
    }

    /**
     * Returns the bounded worker startup handshake timeout.
     *
     * @return startup timeout
     */
    public Duration startupTimeout() {
        return startupTimeout;
    }

    /**
     * Returns whether worker startup must fail closed when OS-level sandboxing primitives
     * (macOS {@code sandbox-exec}, Linux Landlock/seccomp, or Windows restricted ACLs/Job Objects)
     * are unavailable in the current environment.
     *
     * @return {@code true} to abort startup instead of falling back to audit-hook-only isolation
     */
    public boolean sandboxFailClosed() {
        return sandboxFailClosed;
    }

    private static Optional<Path> resolvePython(final Path home) {
        final String explicit = System.getProperty(PROP_EXECUTABLE);
        if (explicit != null && !explicit.isBlank()) {
            return validateExternalExecutable(Path.of(explicit.trim()));
        }
        final List<Path> managedCandidates = isWindows()
                ? List.of(home.resolve("python/runtime/python.exe"), home.resolve("python/venv/Scripts/python.exe"))
                : List.of(
                        home.resolve("python/runtime/bin/python3"),
                        home.resolve("python/venv/bin/python3"),
                        home.resolve("python/runtime/bin/python"));
        for (Path candidate : managedCandidates) {
            if (isConfinedRegularFile(home, candidate)) {
                return Optional.of(candidate.toAbsolutePath().normalize());
            }
        }
        final String envExec = System.getenv(ENV_PYTHON_EXECUTABLE);
        if (envExec != null && !envExec.isBlank()) {
            return validateExternalExecutable(Path.of(envExec.trim()));
        }
        return findOnPath(isWindows() ? List.of("python.exe", "python3.exe") : List.of("python3", "python"));
    }

    private static Optional<Path> resolveUv(final Path home) {
        final Path managed = isWindows() ? home.resolve("python/uv.exe") : home.resolve("python/uv");
        if (isConfinedRegularFile(home, managed)) {
            return Optional.of(managed.toAbsolutePath().normalize());
        }
        return findOnPath(isWindows() ? List.of("uv.exe") : List.of("uv"));
    }

    private static Optional<Path> findOnPath(final List<String> binaryNames) {
        final String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return Optional.empty();
        }
        final List<String> entries = new ArrayList<>();
        for (String part : pathEnv.split(java.io.File.pathSeparator)) {
            if (!part.isBlank()) {
                entries.add(part.trim());
            }
        }
        for (String name : binaryNames) {
            for (String dir : entries) {
                try {
                    final Path candidate =
                            Path.of(dir).resolve(name).toAbsolutePath().normalize();
                    if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                        return Optional.of(candidate);
                    }
                } catch (RuntimeException invalidPath) {
                    // Ignore malformed PATH segments
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> validateExternalExecutable(final Path candidate) {
        try {
            final Path normalized = candidate.toAbsolutePath().normalize();
            if (Files.isRegularFile(normalized)) {
                return Optional.of(normalized);
            }
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean isConfinedRegularFile(final Path home, final Path candidate) {
        final Path normalized = candidate.toAbsolutePath().normalize();
        if (!normalized.startsWith(home)) {
            return false;
        }
        for (Path current = normalized; current != null; current = current.getParent()) {
            try {
                final BasicFileAttributes attrs =
                        Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attrs.isSymbolicLink() || attrs.isOther()) {
                    return false;
                }
                if (current.equals(normalized) && !attrs.isRegularFile()) {
                    return false;
                }
            } catch (IOException | RuntimeException unavailable) {
                return false;
            }
            if (current.equals(home)) {
                return true;
            }
        }
        return false;
    }

    private static Duration parseTimeout(final String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_STARTUP_TIMEOUT;
        }
        try {
            return clampTimeout(Duration.ofMillis(Long.parseLong(raw.trim())));
        } catch (NumberFormatException invalid) {
            return DEFAULT_STARTUP_TIMEOUT;
        }
    }

    private static Duration clampTimeout(final Duration timeout) {
        if (timeout.compareTo(MIN_STARTUP_TIMEOUT) < 0) {
            return MIN_STARTUP_TIMEOUT;
        }
        if (timeout.compareTo(MAX_STARTUP_TIMEOUT) > 0) {
            return MAX_STARTUP_TIMEOUT;
        }
        return timeout;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
