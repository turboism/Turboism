package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryNativeMethodTransformer;
import dev.turboism.adapter.cubism.filechooser.NativeFileChooserHistoryBridge;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;

/**
 * Installs the verified file-chooser history transformer: before/after bridge
 * calls on the two save-dialog methods of {@code com.live2d.ui.window.n}.
 * Install/close are idempotent.
 */
public final class VerifiedFileChooserHistoryHookInstaller implements AutoCloseable {

    private final FileChooserHistoryHostProfile profile;
    private final HookInstallSession session;
    private NativeFileChooserHistoryBridge bridge;

    /**
     * Creates a new {@code VerifiedFileChooserHistoryHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param service the service
     */
    public VerifiedFileChooserHistoryHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final FileChooserHistoryHostProfile profile,
            final FileChooserHistoryService service) {
        this(instrumentation, hostClassLoader, profile, service, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param service the service
     */
    public VerifiedFileChooserHistoryHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final FileChooserHistoryHostProfile profile,
            final FileChooserHistoryService service,
            final LoadedClassIndex loadedClasses) {
        this(
                instrumentation,
                hostClassLoader,
                profile,
                Objects.requireNonNull(service, "service"),
                loadedClasses,
                true);
    }

    /**
     * Creates an installer for early ({@code HOST_RESOLVED}) transformer installation without
     * publishing the native bridge until {@link #bind(FileChooserHistoryService)} runs.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     */
    public VerifiedFileChooserHistoryHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final FileChooserHistoryHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        this(instrumentation, hostClassLoader, profile, null, loadedClasses, false);
    }

    private VerifiedFileChooserHistoryHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final FileChooserHistoryHostProfile profile,
            final FileChooserHistoryService service,
            final LoadedClassIndex loadedClasses,
            final boolean bindOnInstall) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final FileChooserHistoryHostProfile reviewed = Objects.requireNonNull(profile, "profile");
        this.profile = reviewed;
        final FileChooserHistoryNativeMethodTransformer transformer = new FileChooserHistoryNativeMethodTransformer(
                reviewed.fileChooserClassInternalName(), reviewed.saveDialogMethods(), hostClassLoader);
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(VerifiedHookInstallerSupport.toBinaryName(reviewed.fileChooserClassInternalName())))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(bindOnInstall ? () -> bind(service) : () -> {}, this::uninstallBridge)
                .afterRetransform(retransformed -> RuntimeDiagnostics.debug(
                        "file-chooser", "Installed verified file-chooser hooks; retransformed=" + retransformed.size()))
                .build();
    }

    /**
     * Publishes the native file-chooser history bridge once the runtime service is available.
     *
     * @param service the runtime file-chooser history service
     */
    public synchronized void bind(final FileChooserHistoryService service) {
        final NativeFileChooserHistoryBridge next =
                new NativeFileChooserHistoryBridge(Objects.requireNonNull(service, "service"), profile);
        this.bridge = next;
        NativeFileChooserHistoryBridge.install(next);
    }

    private synchronized void uninstallBridge() {
        final NativeFileChooserHistoryBridge active = this.bridge;
        if (active != null) {
            this.bridge = null;
            NativeFileChooserHistoryBridge.uninstall(active);
        }
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public void install() throws Exception {
        session.install();
    }

    @Override
    public void close() {
        session.close();
    }
}
