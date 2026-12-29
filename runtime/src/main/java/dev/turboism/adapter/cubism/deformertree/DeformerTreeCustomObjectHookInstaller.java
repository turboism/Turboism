package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.customtree.CustomTreeHookInstallerSupport;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;

/**
 * Installs and cleanly restores the bytecode hook backing Deformer tree custom objects.
 */
public final class DeformerTreeCustomObjectHookInstaller implements AutoCloseable {

    private static final String DEFORMER_PANEL_NOT_PATCHED_MESSAGE =
            "Deformer palette controller was not patched for custom objects.";
    private static final String INSTALL_FAILED_MESSAGE = "Deformer tree custom object hook installation failed.";

    private final CustomTreeHookInstallerSupport support;

    /**
     * Prepares the bridge and transformer for {@code hostLoader} using the default profile.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param coordinator session-owned custom object coordinator
     * @throws ReflectiveOperationException when mandatory Deformer palette members are absent
     */
    public DeformerTreeCustomObjectHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final DeformerTreeCustomObjectCoordinator coordinator)
            throws ReflectiveOperationException {
        this(instrumentation, hostLoader, coordinator, DeformerTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Prepares the bridge and transformer for {@code hostLoader} using a reviewed version profile.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param coordinator session-owned custom object coordinator
     * @param profile reviewed Deformer tree selector profile for the running Cubism version
     * @throws ReflectiveOperationException when mandatory Deformer palette members are absent
     */
    public DeformerTreeCustomObjectHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final DeformerTreeCustomObjectCoordinator coordinator,
            final DeformerTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(profile, "profile");
        final DeformerTreeCustomObjectBridge bridge =
                new DeformerTreeCustomObjectBridge(hostLoader, coordinator, profile);
        final DeformerTreeCustomObjectTransformer transformer =
                new DeformerTreeCustomObjectTransformer(hostLoader, profile);
        this.support = new CustomTreeHookInstallerSupport(
                instrumentation,
                hostLoader,
                profile,
                List.of(),
                bridge::install,
                bridge::close,
                transformer,
                transformer::panelSites,
                DEFORMER_PANEL_NOT_PATCHED_MESSAGE,
                INSTALL_FAILED_MESSAGE);
    }

    /**
     * Installs the bridge slots and retransforms the Deformer palette targets.
     *
     * @throws Exception when bridge slot installation or class retransformation fails
     */
    public synchronized void install() throws Exception {
        support.install();
    }

    @Override
    public synchronized void close() {
        support.close();
    }
}
