package dev.turboism.bootstrap.installer.physics;

import dev.turboism.adapter.cubism.physics.NativePhysicsEditorBridge;
import dev.turboism.adapter.cubism.physics.PhysicsEditorConstructorTransformer;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorHostProfile;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;

/** Owns the exact-version Physics Settings panel constructor transformer. */
public final class VerifiedPhysicsEditorHookInstaller implements AutoCloseable {

    private final PhysicsEditorHostProfile profile;
    private final HookInstallSession session;
    private PhysicsEditorCoordinator boundCoordinator;

    /**
     * Creates a new {@code VerifiedPhysicsEditorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param profile the profile
     */
    public VerifiedPhysicsEditorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final PhysicsEditorCoordinator coordinator,
            final PhysicsEditorHostProfile profile) {
        this(instrumentation, hostClassLoader, coordinator, profile, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param profile the profile
     */
    public VerifiedPhysicsEditorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final PhysicsEditorCoordinator coordinator,
            final PhysicsEditorHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        this(
                instrumentation,
                hostClassLoader,
                Objects.requireNonNull(coordinator, "coordinator"),
                profile,
                loadedClasses,
                true);
    }

    /**
     * Creates an installer for early ({@code HOST_RESOLVED}) transformer installation without
     * publishing the native bridge until {@link #bind(PhysicsEditorCoordinator)} runs.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     */
    public VerifiedPhysicsEditorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final PhysicsEditorHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        this(instrumentation, hostClassLoader, null, profile, loadedClasses, false);
    }

    private VerifiedPhysicsEditorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final PhysicsEditorCoordinator coordinator,
            final PhysicsEditorHostProfile profile,
            final LoadedClassIndex loadedClasses,
            final boolean bindOnInstall) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        final PhysicsEditorConstructorTransformer transformer =
                new PhysicsEditorConstructorTransformer(profile.panelOwnerInternalName(), hostClassLoader);
        final String targetClassName = VerifiedHookInstallerSupport.toBinaryName(profile.panelOwnerInternalName());
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(
                                targetClassName,
                                VerifiedHookInstallerSupport.toBinaryName(
                                        PhysicsEditorConstructorTransformer.PREVIEW_OWNER),
                                VerifiedHookInstallerSupport.toBinaryName(
                                        PhysicsEditorConstructorTransformer.PARAMETER_PANEL_OWNER)))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(bindOnInstall ? () -> bind(coordinator) : () -> {}, this::uninstallBridge)
                .afterRetransform(retransformed ->
                        RuntimeDiagnostics.debug("physics-editor", "Installed verified physics editor hook"))
                .build();
    }

    /**
     * Publishes the native physics-editor bridge once the runtime coordinator is available.
     *
     * @param coordinator the runtime physics-editor coordinator
     */
    public synchronized void bind(final PhysicsEditorCoordinator coordinator) {
        final PhysicsEditorCoordinator next = Objects.requireNonNull(coordinator, "coordinator");
        this.boundCoordinator = next;
        NativePhysicsEditorBridge.install(next, profile);
    }

    private synchronized void uninstallBridge() {
        final PhysicsEditorCoordinator active = this.boundCoordinator;
        if (active != null) {
            this.boundCoordinator = null;
            NativePhysicsEditorBridge.uninstall(active);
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
