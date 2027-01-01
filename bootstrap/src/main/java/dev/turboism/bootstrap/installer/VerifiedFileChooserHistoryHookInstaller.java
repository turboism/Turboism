package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryNativeMethodTransformer;
import dev.turboism.adapter.cubism.filechooser.NativeFileChooserHistoryBridge;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Installs the verified file-chooser history transformer: before/after bridge
 * calls on the two save-dialog methods of {@code com.live2d.ui.window.n}.
 * Install/close are idempotent.
 */
public final class VerifiedFileChooserHistoryHookInstaller implements AutoCloseable {

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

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
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final FileChooserHistoryHostProfile reviewed = Objects.requireNonNull(profile, "profile");
        final FileChooserHistoryNativeMethodTransformer transformer = new FileChooserHistoryNativeMethodTransformer(
                reviewed.fileChooserClassInternalName(), reviewed.saveDialogMethods(), hostClassLoader);
        final NativeFileChooserHistoryBridge bridge =
                new NativeFileChooserHistoryBridge(Objects.requireNonNull(service, "service"), reviewed);
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.file-chooser.history",
                "file-chooser history",
                Set.of(VerifiedHookInstallerSupport.toBinaryName(reviewed.fileChooserClassInternalName())),
                () -> List.of(transformer),
                () -> NativeFileChooserHistoryBridge.install(bridge),
                () -> NativeFileChooserHistoryBridge.uninstall(bridge),
                retransformed -> RuntimeDiagnostics.debug(
                        "file-chooser", "Installed verified file-chooser hooks; retransformed=" + retransformed.size()),
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
    }

    @Override
    public synchronized void close() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
