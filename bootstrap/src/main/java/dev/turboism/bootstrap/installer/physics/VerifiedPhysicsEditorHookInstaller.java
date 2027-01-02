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

    private final HookInstallSession session;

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
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(coordinator, "coordinator");
        Objects.requireNonNull(profile, "profile");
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
                .bridge(
                        () -> NativePhysicsEditorBridge.install(coordinator, profile),
                        () -> NativePhysicsEditorBridge.uninstall(coordinator))
                .afterRetransform(retransformed ->
                        RuntimeDiagnostics.debug("physics-editor", "Installed verified physics editor hook"))
                .build();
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
