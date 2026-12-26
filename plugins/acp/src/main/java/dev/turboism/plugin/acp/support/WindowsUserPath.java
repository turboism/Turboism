package dev.turboism.plugin.acp.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Reads the persisted Windows user PATH when the inherited process PATH omits it.
 *
 * <p>Windows drops or truncates the user PATH in GUI-launched processes when the combined
 * machine and user PATH exceeds legacy limits, or when a CLI wrapper is added after Explorer
 * started.</p>
 */
public final class WindowsUserPath {

    private static final String SYSTEM_ROOT = "SystemRoot";
    private static final String POWERSHELL = "System32/WindowsPowerShell/v1.0/powershell.exe";
    private static final String NO_PROFILE = "-NoProfile";
    private static final String NON_INTERACTIVE = "-NonInteractive";
    private static final String COMMAND = "-Command";
    private static final String POWERSHELL_MODULE_PATH = "PSModulePath";
    private static final String WINDOWS_PATH_SEPARATOR = ";";
    private static final String DOUBLE_QUOTE = "\"";
    private static final long QUERY_TIMEOUT_SECONDS = 5L;
    private static final long CACHE_TTL_NANOS = TimeUnit.MINUTES.toNanos(5);
    private static final int MAX_DIRECTORIES = 256;
    private static final String QUERY = """
            [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
            $userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
            if ($userPath) { [Console]::WriteLine([Environment]::ExpandEnvironmentVariables($userPath)) }
            """;

    private static final Object CACHE_LOCK = new Object();
    private static volatile CachedPaths cached;

    private record CachedPaths(long checkedAtNanos, List<Path> directories) {}

    private WindowsUserPath() {}

    /** Clears the cached user PATH so the next discovery re-reads the Windows registry. */
    public static void invalidate() {
        cached = null;
    }

    /** Returns the cached Windows user PATH directories, querying PowerShell on expiry. */
    static List<Path> directories() {
        final CachedPaths current = cached;
        if (current != null && System.nanoTime() - current.checkedAtNanos() < CACHE_TTL_NANOS) {
            return current.directories();
        }
        synchronized (CACHE_LOCK) {
            final CachedPaths refreshed = cached;
            if (refreshed != null && System.nanoTime() - refreshed.checkedAtNanos() < CACHE_TTL_NANOS) {
                return refreshed.directories();
            }
            final List<Path> loaded = queryUserPath();
            cached = new CachedPaths(System.nanoTime(), loaded);
            return loaded;
        }
    }

    /**
     * Splits a semicolon-delimited Windows PATH string into deduplicated directory paths.
     *
     * @param rawPath the raw path
     * @return the result
     */
    public static List<Path> parseDirectories(final String rawPath) {
        if (rawPath == null || rawPath.isBlank()) return List.of();
        final LinkedHashSet<Path> directories = new LinkedHashSet<>();
        for (String token : rawPath.split(Pattern.quote(WINDOWS_PATH_SEPARATOR))) {
            final String entry = stripQuotes(token.strip());
            if (entry.isBlank()) continue;
            try {
                directories.add(Path.of(entry));
                if (directories.size() >= MAX_DIRECTORIES) break;
            } catch (InvalidPathException ignored) {
                // Skip malformed PATH entries that cannot host an executable.
            }
        }
        return List.copyOf(directories);
    }

    private static String stripQuotes(final String value) {
        if (value.length() >= 2 && value.startsWith(DOUBLE_QUOTE) && value.endsWith(DOUBLE_QUOTE)) {
            return value.substring(1, value.length() - 1).strip();
        }
        return value;
    }

    private static List<Path> queryUserPath() {
        final String systemRoot = System.getenv(SYSTEM_ROOT);
        if (systemRoot == null || systemRoot.isBlank()) return List.of();
        Process process = null;
        try {
            final Path powershell = Path.of(systemRoot).resolve(POWERSHELL);
            final ProcessBuilder command = new ProcessBuilder(
                            powershell.toString(), NO_PROFILE, NON_INTERACTIVE, COMMAND, QUERY)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            command.environment().remove(POWERSHELL_MODULE_PATH);
            process = command.start();
            if (!process.waitFor(QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return List.of();
            }
            try (var output = process.inputReader(StandardCharsets.UTF_8)) {
                return parseDirectories(output.readLine());
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException | SecurityException failure) {
            return List.of();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return List.of();
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }
}
