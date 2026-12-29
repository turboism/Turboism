package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.customtree.CustomTreeHookInstallerSupport;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Installs and cleanly restores the bytecode hook backing Parts tree custom objects.
 */
public final class PartsTreeCustomObjectHookInstaller implements AutoCloseable {

    private static final String PARTS_PANEL_NOT_PATCHED_MESSAGE =
            "Parts palette controller was not patched for custom objects.";
    private static final String INSTALL_FAILED_MESSAGE = "Parts tree custom object hook installation failed.";

    private final CustomTreeHookInstallerSupport support;

    /**
     * Prepares the bridge and transformer for {@code hostLoader} using the default profile.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param coordinator session-owned custom object coordinator
     * @throws ReflectiveOperationException when mandatory Parts palette members are absent
     */
    public PartsTreeCustomObjectHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final PartsTreeCustomObjectCoordinator coordinator)
            throws ReflectiveOperationException {
        this(instrumentation, hostLoader, coordinator, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Prepares the bridge and transformer for {@code hostLoader} using a reviewed version profile.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param coordinator session-owned custom object coordinator
     * @param profile reviewed Parts tree selector profile for the running Cubism version
     * @throws ReflectiveOperationException when mandatory Parts palette members are absent
     */
    public PartsTreeCustomObjectHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final PartsTreeCustomObjectCoordinator coordinator,
            final PartsTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(profile, "profile");
        final PartsTreeCustomObjectBridge bridge = new PartsTreeCustomObjectBridge(hostLoader, coordinator, profile);
        final PartsTreeCustomObjectTransformer transformer = new PartsTreeCustomObjectTransformer(hostLoader, profile);
        final List<String> optionalTargets = new ArrayList<>();
        if (profile.partsTableModelOwner() != null) {
            optionalTargets.add(profile.partsTableModelOwner());
        }
        optionalTargets.add(profile.inspectorCtrlOwner());
        this.support = new CustomTreeHookInstallerSupport(
                instrumentation,
                hostLoader,
                profile,
                optionalTargets,
                bridge::install,
                bridge::close,
                transformer,
                transformer::panelSites,
                PARTS_PANEL_NOT_PATCHED_MESSAGE,
                INSTALL_FAILED_MESSAGE);
    }

    /**
     * Installs the bridge slots and retransforms the Parts palette targets.
     *
     * @throws java.lang.Exception if installation or retransformation fails
     */
    public synchronized void install() throws Exception {
        support.install();
    }

    @Override
    public synchronized void close() {
        support.close();
    }
}
