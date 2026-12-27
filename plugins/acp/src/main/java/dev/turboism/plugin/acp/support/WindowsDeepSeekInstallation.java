package dev.turboism.plugin.acp.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Finds the desktop CLI when the Windows installer used a custom directory. */
public final class WindowsDeepSeekInstallation {
    static final String CLI_NAME = "dsh";
    private static final String CLI_DIRECTORY = "resources/runtime/cli/bin";
    private static final String SYSTEM_ROOT = "SystemRoot";
    private static final String POWERSHELL = "System32/WindowsPowerShell/v1.0/powershell.exe";
    private static final String NO_PROFILE = "-NoProfile";
    private static final String NON_INTERACTIVE = "-NonInteractive";
    private static final String COMMAND = "-Command";
    private static final String POWERSHELL_MODULE_PATH = "PSModulePath";
    private static final long QUERY_TIMEOUT_SECONDS = 5L;
    private static final long MAX_INSTALLATIONS = 16L;
    private static final String QUERY = """
            [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
            $uninstallKeys = @(
                'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*',
                'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*',
                'HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*'
            )
            Get-ItemProperty -Path $uninstallKeys -ErrorAction SilentlyContinue |
                Where-Object { $_.DisplayName -eq 'DeepSeek Harness' -and $_.InstallLocation } |
                ForEach-Object { [Console]::WriteLine($_.InstallLocation) }
            """;

    private WindowsDeepSeekInstallation() {}

    /**
     * Handles cli directories.
     *
     * @return the result
     */
    public static List<Path> cliDirectories() {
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
                return cliDirectories(output.lines().limit(MAX_INSTALLATIONS).toList());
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

    /**
     * Handles cli directories.
     *
     * @param installedLocations the installed locations
     * @return the result
     */
    public static List<Path> cliDirectories(final List<String> installedLocations) {
        return installedLocations.stream()
                .map(WindowsDeepSeekInstallation::installedCliDirectory)
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    private static Optional<Path> installedCliDirectory(final String location) {
        try {
            final Path installation = Path.of(location.strip());
            return installation.isAbsolute()
                    ? Optional.of(installation.resolve(CLI_DIRECTORY).normalize())
                    : Optional.empty();
        } catch (InvalidPathException invalid) {
            return Optional.empty();
        }
    }
}
