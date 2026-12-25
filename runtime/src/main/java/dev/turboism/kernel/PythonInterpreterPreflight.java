package dev.turboism.kernel;

import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonVersionSpec;
import dev.turboism.sdk.io.BoundedInput;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Bounded, event-driven preflight validator that checks a Python plugin's {@code python.requiresPython}
 * PEP 440 constraint against the configured CPython interpreter version before staging or installing
 * a Python plugin ZIP.
 */
public final class PythonInterpreterPreflight {

    /** Rejection code when a plugin declares {@code requiresPython} but no CPython executable is configured. */
    public static final String CODE_RUNTIME_UNAVAILABLE = "PYTHON_RUNTIME_UNAVAILABLE";

    /** Rejection code when the configured CPython executable fails to report a parseable version in time. */
    public static final String CODE_VERSION_UNAVAILABLE = "PYTHON_VERSION_UNAVAILABLE";

    /** Rejection code when the configured CPython version does not satisfy {@code python.requiresPython}. */
    public static final String CODE_VERSION_INCOMPATIBLE = "PYTHON_VERSION_INCOMPATIBLE";

    private static final long PROBE_TIMEOUT_SECONDS = 5L;
    private static final int MAX_PROBE_OUTPUT_BYTES = 256;
    private static final int MAX_CACHE_ENTRIES = 16;

    private static final ConcurrentHashMap<ProbeCacheKey, Optional<String>> VERSION_CACHE = new ConcurrentHashMap<>();

    private PythonInterpreterPreflight() {}

    /**
     * Validates an optional {@code python.requiresPython} specifier against the CPython interpreter
     * resolved for {@code turboismHome}.
     *
     * <p>When {@code requiresPython} is empty, returns compatible without probing any interpreter so
     * packages without a Python version constraint never trigger unnecessary subprocesses or block
     * offline/headless environments.</p>
     *
     * @param turboismHome Turboism home directory used to resolve managed or configured CPython
     * @param requiresPython optional PEP 440 version specifier from {@code plugin.json}
     * @return preflight compatibility verdict
     */
    public static CheckResult checkRequiresPython(final Path turboismHome, final Optional<String> requiresPython) {
        Objects.requireNonNull(requiresPython, "requiresPython");
        if (requiresPython.isEmpty() || requiresPython.orElseThrow().isBlank()) {
            return CheckResult.ok();
        }
        final String specText = requiresPython.orElseThrow().trim();
        final PythonVersionSpec spec;
        try {
            spec = PythonVersionSpec.parse(specText);
        } catch (IllegalArgumentException invalidSpec) {
            return CheckResult.rejected(
                    CODE_VERSION_INCOMPATIBLE,
                    "Invalid python.requiresPython specifier '" + specText + "': " + invalidSpec.getMessage(),
                    specText,
                    null);
        }
        final Path home = turboismHome != null
                ? turboismHome
                : Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        if (!config.enabled() || config.pythonExecutable().isEmpty()) {
            return CheckResult.rejected(
                    CODE_RUNTIME_UNAVAILABLE,
                    "Python runtime is not configured to satisfy plugin requiresPython constraint '" + specText + "'.",
                    specText,
                    null);
        }
        final Optional<String> version =
                probeInterpreterVersion(config.pythonExecutable().orElseThrow());
        if (version.isEmpty()) {
            return CheckResult.rejected(
                    CODE_VERSION_UNAVAILABLE,
                    "Unable to determine CPython interpreter version to satisfy requiresPython '" + specText + "'.",
                    specText,
                    null);
        }
        return evaluateVersion(spec, version.orElseThrow());
    }

    /**
     * Deterministic evaluation seam for checking {@code requiresPython} against a known interpreter
     * version string without spawning a subprocess.
     *
     * @param requiresPython optional PEP 440 version specifier
     * @param interpreterVersion optional CPython version string (empty when no interpreter is configured)
     * @return preflight compatibility verdict
     */
    public static CheckResult checkRequiresPython(
            final Optional<String> requiresPython, final Optional<String> interpreterVersion) {
        Objects.requireNonNull(requiresPython, "requiresPython");
        Objects.requireNonNull(interpreterVersion, "interpreterVersion");
        if (requiresPython.isEmpty() || requiresPython.orElseThrow().isBlank()) {
            return CheckResult.ok();
        }
        final String specText = requiresPython.orElseThrow().trim();
        final PythonVersionSpec spec;
        try {
            spec = PythonVersionSpec.parse(specText);
        } catch (IllegalArgumentException invalidSpec) {
            return CheckResult.rejected(
                    CODE_VERSION_INCOMPATIBLE,
                    "Invalid python.requiresPython specifier '" + specText + "': " + invalidSpec.getMessage(),
                    specText,
                    null);
        }
        if (interpreterVersion.isEmpty() || interpreterVersion.orElseThrow().isBlank()) {
            return CheckResult.rejected(
                    CODE_RUNTIME_UNAVAILABLE,
                    "Python runtime is not configured to satisfy plugin requiresPython constraint '" + specText + "'.",
                    specText,
                    null);
        }
        return evaluateVersion(spec, interpreterVersion.orElseThrow().trim());
    }

    /** Clears the cached interpreter version probes so the next explicit check probes freshly. */
    public static void clearVersionCache() {
        VERSION_CACHE.clear();
    }

    private static CheckResult evaluateVersion(final PythonVersionSpec spec, final String rawVersion) {
        final boolean matches;
        try {
            matches = spec.matches(rawVersion);
        } catch (IllegalArgumentException invalidVersion) {
            return CheckResult.rejected(
                    CODE_VERSION_UNAVAILABLE,
                    "Unparseable CPython interpreter version '"
                            + rawVersion
                            + "' while checking requiresPython '"
                            + spec
                            + "'.",
                    spec.toString(),
                    rawVersion);
        }
        if (!matches) {
            return CheckResult.rejected(
                    CODE_VERSION_INCOMPATIBLE,
                    "Python interpreter version "
                            + rawVersion
                            + " does not satisfy plugin requiresPython constraint '"
                            + spec
                            + "'.",
                    spec.toString(),
                    rawVersion);
        }
        return CheckResult.ok();
    }

    static Optional<String> probeInterpreterVersion(final Path pythonExecutable) {
        final Path normalized = pythonExecutable.toAbsolutePath().normalize();
        final ProbeCacheKey cacheKey = cacheKeyFor(normalized);
        if (cacheKey != null) {
            final Optional<String> cached = VERSION_CACHE.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        final Optional<String> probed = executeVersionProbe(normalized);
        if (cacheKey != null) {
            if (VERSION_CACHE.size() >= MAX_CACHE_ENTRIES) {
                VERSION_CACHE.clear();
            }
            VERSION_CACHE.put(cacheKey, probed);
        }
        return probed;
    }

    private static Optional<String> executeVersionProbe(final Path executable) {
        final ProcessBuilder builder =
                new ProcessBuilder(executable.toString(), "-c", "import sys; print(sys.version.split()[0])");
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process = null;
        try {
            process = builder.start();
            final boolean finished = process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return Optional.empty();
            }
            if (process.exitValue() != 0) {
                return Optional.empty();
            }
            final byte[] raw;
            try (InputStream in = process.getInputStream()) {
                raw = BoundedInput.readNBytes(
                        in,
                        MAX_PROBE_OUTPUT_BYTES,
                        () -> new IllegalArgumentException("Python version probe output exceeded limit"));
            }
            final String line = new String(raw, StandardCharsets.UTF_8).trim();
            if (line.isEmpty()) {
                return Optional.empty();
            }
            final int newline = line.indexOf('\n');
            final String firstLine = (newline >= 0 ? line.substring(0, newline) : line).trim();
            if (firstLine.isEmpty()) {
                return Optional.empty();
            }
            PythonVersionSpec.parseInterpreterVersion(firstLine);
            return Optional.of(firstLine);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return Optional.empty();
        } catch (IOException | RuntimeException failure) {
            if (process != null) {
                process.destroyForcibly();
            }
            return Optional.empty();
        }
    }

    private static ProbeCacheKey cacheKeyFor(final Path executable) {
        try {
            final BasicFileAttributes attrs =
                    Files.readAttributes(executable, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return new ProbeCacheKey(executable, attrs.lastModifiedTime().toMillis(), attrs.size());
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    private record ProbeCacheKey(Path executable, long lastModifiedMillis, long sizeBytes) {}

    /**
     * Preflight compatibility verdict for {@code python.requiresPython}.
     *
     * @param compatible {@code true} when the plugin may proceed to staging/install
     * @param code machine-readable status or rejection code
     * @param message human-readable diagnostic message
     * @param requiredSpec optional {@code requiresPython} specifier that failed validation
     * @param detectedVersion optional detected CPython version string when available
     */
    public record CheckResult(
            boolean compatible,
            String code,
            String message,
            Optional<String> requiredSpec,
            Optional<String> detectedVersion) {

        /**
         * Canonical compact constructor normalizing optional metadata fields.
         *
         * @param compatible {@code true} when the plugin may proceed to staging/install
         * @param code machine-readable status or rejection code
         * @param message human-readable diagnostic message
         * @param requiredSpec optional {@code requiresPython} specifier
         * @param detectedVersion optional detected CPython version string
         */
        public CheckResult {
            requiredSpec = requiredSpec == null ? Optional.empty() : requiredSpec;
            detectedVersion = detectedVersion == null ? Optional.empty() : detectedVersion;
        }

        /**
         * Backwards-compatible constructor omitting structured specifier and version metadata.
         *
         * @param compatible {@code true} when the plugin may proceed to staging/install
         * @param code machine-readable status or rejection code
         * @param message human-readable diagnostic message
         */
        public CheckResult(final boolean compatible, final String code, final String message) {
            this(compatible, code, message, Optional.empty(), Optional.empty());
        }

        static CheckResult ok() {
            return new CheckResult(true, "OK", "", Optional.empty(), Optional.empty());
        }

        static CheckResult rejected(final String code, final String message) {
            return new CheckResult(false, code, message, Optional.empty(), Optional.empty());
        }

        static CheckResult rejected(
                final String code, final String message, final String requiredSpec, final String detectedVersion) {
            return new CheckResult(
                    false,
                    code,
                    message,
                    Optional.ofNullable(requiredSpec).filter(v -> !v.isBlank()),
                    Optional.ofNullable(detectedVersion).filter(v -> !v.isBlank()));
        }
    }
}
