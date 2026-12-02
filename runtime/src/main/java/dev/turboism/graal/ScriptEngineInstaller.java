package dev.turboism.graal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Runs the installed Windows helper so the settings UI shares its download and verification logic. */
public final class ScriptEngineInstaller {
    private static final String WINDOWS = "windows";
    private static final String OS_NAME = "os.name";
    private static final String SYSTEM_ROOT = "SystemRoot";
    private static final String TURBOISM_HOME = "turboism.home";
    private static final String ENGINE_MANIFEST = "script-engine.json";
    private static final String INSTALLER = "install-script-engine.ps1";
    private static final String INSTALL_LOG = "logs/script-engine-install.log";
    private static final String POWERSHELL = "System32/WindowsPowerShell/v1.0/powershell.exe";
    private static final String NO_PROFILE = "-NoProfile";
    private static final String NON_INTERACTIVE = "-NonInteractive";
    private static final String EXECUTION_POLICY = "-ExecutionPolicy";
    private static final String BYPASS = "Bypass";
    private static final String FILE = "-File";
    private static final String HOME_PATH = "-HomePath";
    private static final String POWERSHELL_MODULE_PATH = "PSModulePath";

    private final Path home;
    private final Path powershell;
    private CompletableFuture<Integer> active;

    private ScriptEngineInstaller(final Path home, final Path powershell) {
        this.home = home;
        this.powershell = powershell;
    }

    /** @return the download service when the Windows installation provides the engine helper */
    public static Optional<ScriptEngineInstaller> discover() {
        final String configuredHome = System.getProperty(TURBOISM_HOME);
        final String windowsRoot = System.getenv(SYSTEM_ROOT);
        if (configuredHome == null
                || configuredHome.isBlank()
                || windowsRoot == null
                || windowsRoot.isBlank()
                || !System.getProperty(OS_NAME).toLowerCase(Locale.ROOT).startsWith(WINDOWS)) {
            return Optional.empty();
        }
        final Path home = Path.of(configuredHome).toAbsolutePath().normalize();
        final Path powershell = Path.of(windowsRoot).resolve(POWERSHELL);
        return Files.isRegularFile(home.resolve(ENGINE_MANIFEST), LinkOption.NOFOLLOW_LINKS)
                        && Files.isRegularFile(home.resolve(INSTALLER), LinkOption.NOFOLLOW_LINKS)
                        && Files.isRegularFile(powershell)
                ? Optional.of(new ScriptEngineInstaller(home, powershell))
                : Optional.empty();
    }

    /**
     * Starts or reuses the manual engine download for this installation.
     *
     * @return the helper process exit code when installation ends
     * @throws IOException if the helper process cannot start
     */
    public synchronized CompletableFuture<Integer> install() throws IOException {
        if (active != null && !active.isDone()) {
            return active;
        }
        final ProcessBuilder builder = new ProcessBuilder(
                        powershell.toString(),
                        NO_PROFILE,
                        NON_INTERACTIVE,
                        EXECUTION_POLICY,
                        BYPASS,
                        FILE,
                        home.resolve(INSTALLER).toString(),
                        HOME_PATH,
                        home.toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(
                        home.resolve(INSTALL_LOG).toFile()));
        builder.environment().remove(POWERSHELL_MODULE_PATH);
        final Process process = builder.start();
        active = process.onExit().thenApply(Process::exitValue);
        return active;
    }
}
