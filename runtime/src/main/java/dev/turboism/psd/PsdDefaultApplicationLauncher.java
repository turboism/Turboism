package dev.turboism.psd;

import dev.turboism.runtime.env.HostOperatingSystem;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Runtime-private seam that hands one validated, runtime-allocated PSD to the system's default
 * application.
 *
 * <p>The launcher accepts an explicit executable path without parsing a shell command and
 * never changes file associations. The caller must already have validated the allocation and the
 * plugin's process permission. A missing desktop or missing association is reported as a failure to
 * open; it must not be worked around by editing system settings.</p>
 */
@FunctionalInterface
interface PsdDefaultApplicationLauncher {
    /** Requests that the operating system open this exact regular file. */
    void launch(Path file) throws IOException;

    /** Launches a selected executable without a shell; blank retains the default association. */
    default void launch(final Path file, final String executablePath) throws IOException {
        if (executablePath.isBlank()) {
            launch(file);
            return;
        }
        customApplication(file, executablePath).start();
    }

    /** Validates and constructs the exact two-argument invocation without starting a process. */
    static ProcessBuilder customApplication(final Path file, final String executablePath) throws IOException {
        final String normalized = stripMatchingQuotes(executablePath.strip());
        final Path executable = Path.of(normalized);
        if (!executable.isAbsolute() || !Files.isRegularFile(executable) || !Files.isExecutable(executable)) {
            throw new IOException("PSD application must be an absolute executable file");
        }
        return new ProcessBuilder(executable.toString(), file.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
    }

    /** Strips one pair of outer double quotes pasted from Windows Explorer Copy as path. */
    private static String stripMatchingQuotes(final String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1).strip();
        }
        return value;
    }

    /** The production launcher: AWT desktop when available, otherwise a bounded OS fallback. */
    static PsdDefaultApplicationLauncher system() {
        return PsdDefaultApplicationLauncher::openWithSystem;
    }

    private static void openWithSystem(final Path file) throws IOException {
        final Path target = Objects.requireNonNull(file, "file");
        final String os = HostOperatingSystem.osName();
        if (!GraphicsEnvironment.isHeadless()
                && Desktop.isDesktopSupported()
                && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            openWithDesktop(target, HostOperatingSystem.isWindows(os));
            return;
        }
        final ProcessBuilder builder;
        if (HostOperatingSystem.isWindows(os)) {
            builder = new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler", target.toString());
        } else if (HostOperatingSystem.isMac(os)) {
            builder = new ProcessBuilder("open", target.toString());
        } else {
            builder = new ProcessBuilder("xdg-open", target.toString());
        }
        builder.start();
    }

    long WINDOWS_DESKTOP_OPEN_TIMEOUT_SECONDS = 30L;

    /** Runs Windows ShellExecute on the COM-STA EDT so UserChoice and DDE handlers do not drop launches. */
    private static void openWithDesktop(final Path target, final boolean windows) throws IOException {
        if (!windows || SwingUtilities.isEventDispatchThread()) {
            Desktop.getDesktop().open(target.toFile());
            return;
        }
        final CountDownLatch completed = new CountDownLatch(1);
        final AtomicReference<IOException> ioFailure = new AtomicReference<>();
        final AtomicReference<RuntimeException> runtimeFailure = new AtomicReference<>();
        EdtDispatch.postDeferred("psd-default-application-launcher", () -> {
            try {
                Desktop.getDesktop().open(target.toFile());
            } catch (IOException ex) {
                ioFailure.set(ex);
            } catch (RuntimeException ex) {
                runtimeFailure.set(ex);
            } finally {
                completed.countDown();
            }
        });
        try {
            if (!completed.await(WINDOWS_DESKTOP_OPEN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("Timed out waiting for EDT to open PSD in default application");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while opening PSD in default application", interrupted);
        }
        if (ioFailure.get() != null) {
            throw ioFailure.get();
        }
        if (runtimeFailure.get() != null) {
            throw runtimeFailure.get();
        }
    }
}
