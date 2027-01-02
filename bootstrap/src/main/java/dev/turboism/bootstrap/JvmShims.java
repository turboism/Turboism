package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.adapter.jdk.PipeImplLoopbackInstaller;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.LoadedClassSnapshot;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * JVM-level shims that are not declared in the hook manifest: startup
 * suppression (which also carries the runtime startup policy verdicts such as
 * safe-mode) and the PipeImpl loopback shim. Owned outside the registry because
 * their lifecycle spans agent attach rather than a hook phase.
 */
final class JvmShims {

    private static final AtomicReference<StartupSuppressionInstaller.Installation> STARTUP_SUPPRESSION =
            new AtomicReference<>();
    private static final AtomicReference<PipeImplLoopbackInstaller.Installation> PIPE_IMPL_SHIM =
            new AtomicReference<>();
    private static final AtomicBoolean SESSION_SAFE_MODE = new AtomicBoolean(false);

    private JvmShims() {}

    static void install(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final Instrumentation instrumentation,
            final AgentOptions options) {
        install(attachmentMode, instrumentation, options, null);
    }

    static void install(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final Instrumentation instrumentation,
            final AgentOptions options,
            final LoadedClassSnapshot loadedClasses) {
        install(attachmentMode, instrumentation, options, loadedClasses, null);
    }

    static void install(
            final StartupSuppressionInstaller.AttachmentMode attachmentMode,
            final Instrumentation instrumentation,
            final AgentOptions options,
            final LoadedClassSnapshot loadedClasses,
            final StartupSuppressionInstaller.HostArtifactContext hostArtifactContext) {
        SESSION_SAFE_MODE.set(options.safeMode());
        final Instrumentation startupInstrumentation =
                HookInstrumentation.wrap(instrumentation, "startup-suppression", loadedClasses, null);
        final StartupSuppressionInstaller.Installation startupSuppression = StartupSuppressionInstaller.install(
                attachmentMode,
                startupInstrumentation,
                options.home(),
                System.getProperty("java.class.path", ""),
                Path.of(System.getProperty("user.dir", ".")),
                options.safeMode(),
                hostArtifactContext,
                code -> RuntimeDiagnostics.debug("bootstrap", "Startup suppression: " + code));
        if (!STARTUP_SUPPRESSION.compareAndSet(null, startupSuppression)) {
            startupSuppression.close();
        }
        RuntimeDiagnostics.debug(
                "bootstrap",
                "Startup suppression status=" + startupSuppression.status() + ", safeMode="
                        + startupSuppression.policy().safeMode() + ", sessionSafeMode=" + options.safeMode());
        final Instrumentation pipeInstrumentation =
                HookInstrumentation.wrap(instrumentation, "pipe-impl-shim", loadedClasses, null);
        final PipeImplLoopbackInstaller.Installation pipeImplShim = PipeImplLoopbackInstaller.install(
                pipeInstrumentation, code -> RuntimeDiagnostics.debug("bootstrap", "Pipe shim: " + code));
        if (!PIPE_IMPL_SHIM.compareAndSet(null, pipeImplShim)) {
            pipeImplShim.close();
        }
        RuntimeDiagnostics.debug(
                "bootstrap",
                "Pipe shim status=" + pipeImplShim.status() + ", transformOutcome=" + pipeImplShim.transformOutcome());
    }

    static boolean safeModeActive() {
        final StartupSuppressionInstaller.Installation suppression = STARTUP_SUPPRESSION.get();
        return SESSION_SAFE_MODE.get()
                || (suppression != null && suppression.policy().safeMode());
    }

    static boolean sessionSafeModeActive() {
        return SESSION_SAFE_MODE.get();
    }

    /**
     * @return the startup policy the suppression shim loaded during install, or
     *     {@code null} when the shim was never installed (test environments)
     */
    static dev.turboism.config.RuntimeStartupConfig startupPolicy() {
        final StartupSuppressionInstaller.Installation suppression = STARTUP_SUPPRESSION.get();
        return suppression == null ? null : suppression.policy();
    }

    static void closeAll(final Consumer<String> warn) {
        SESSION_SAFE_MODE.set(false);
        close(STARTUP_SUPPRESSION.getAndSet(null), warn, "startup suppression");
        close(PIPE_IMPL_SHIM.getAndSet(null), warn, "pipe shim");
    }

    private static void close(final AutoCloseable installation, final Consumer<String> warn, final String name) {
        if (installation == null) {
            return;
        }
        try {
            installation.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            warn.accept("Turboism " + name + " cleanup failed safely");
        }
    }
}
