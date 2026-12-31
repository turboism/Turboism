package dev.turboism.ui.host;

import dev.turboism.runtime.env.HostOperatingSystem;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Opens one directory in the operating system file manager.
 *
 * <p>The utility keeps platform launch logic in one place so feature surfaces share the same
 * availability check and command fallback. It throws when the host cannot start the launch; the
 * caller decides whether to report the failure.</p>
 */
public final class SystemDirectoryOpener {

    private static final String WINDOWS_EXPLORER = "explorer.exe";
    private static final String MACOS_OPEN = "open";
    private static final String LINUX_OPEN = "xdg-open";

    private SystemDirectoryOpener() {}

    /**
     * Opens {@code directory} with the native file manager.
     *
     * @param directory the directory to reveal
     * @throws IOException when the host refuses or cannot start the file manager
     */
    public static void open(final Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        if (!GraphicsEnvironment.isHeadless()
                && Desktop.isDesktopSupported()
                && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(directory.toFile());
            return;
        }
        final String os = HostOperatingSystem.osName();
        final ProcessBuilder builder;
        if (HostOperatingSystem.isWindows(os)) {
            builder = new ProcessBuilder(WINDOWS_EXPLORER, directory.toString());
        } else if (HostOperatingSystem.isMac(os)) {
            builder = new ProcessBuilder(MACOS_OPEN, directory.toString());
        } else {
            builder = new ProcessBuilder(LINUX_OPEN, directory.toString());
        }
        builder.start();
    }
}
