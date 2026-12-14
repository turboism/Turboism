package dev.turboism.adapter.cubism.partstree;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.tree.TreeCellRenderer;

/**
 * Installs and cleanly restores the bytecode hook backing Parts tree custom objects.
 */
public final class PartsTreeCustomObjectHookInstaller implements AutoCloseable {

    private static final String RETRANSFORM_UNAVAILABLE_MESSAGE = "Class retransformation is unavailable.";
    private static final String PARTS_PANEL_NOT_PATCHED_MESSAGE =
            "Parts palette controller was not patched for custom objects.";
    private static final String PARTS_TREE_TABLE_PACKAGE =
            PartsTreeCustomObjectTransformer.PARTS_TREE_TABLE_PREFIX.replace('/', '.');
    private static final String[] KNOWN_RENDERER_SIMPLE_NAMES = {"f", "c"};

    private final Instrumentation instrumentation;
    private final ClassLoader hostLoader;
    private final PartsTreeCustomObjectHostProfile profile;
    private final PartsTreeCustomObjectBridge bridge;
    private final PartsTreeCustomObjectTransformer transformer;
    private final List<Class<?>> targetClasses = new ArrayList<>();
    private boolean installed;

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
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.bridge = new PartsTreeCustomObjectBridge(hostLoader, coordinator);
        this.transformer = new PartsTreeCustomObjectTransformer(hostLoader, profile);
    }

    /** Installs the bridge slots and retransforms the Parts palette targets. */
    public synchronized void install() throws Exception {
        if (installed) {
            return;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(RETRANSFORM_UNAVAILABLE_MESSAGE);
        }
        bridge.install();
        try {
            instrumentation.addTransformer(transformer, true);
            installed = true;
            final Class<?> panelClass = Class.forName(profile.partsPanelOwner().replace('/', '.'), false, hostLoader);
            targetClasses.add(panelClass);
            try {
                final Class<?> tableModelClass =
                        Class.forName(profile.partsTableModelOwner().replace('/', '.'), false, hostLoader);
                targetClasses.add(tableModelClass);
            } catch (final ClassNotFoundException ignored) {
                // Optional on host builds without the separate Parts table-model class.
            }
            try {
                final Class<?> inspectorCtrlClass =
                        Class.forName(profile.inspectorCtrlOwner().replace('/', '.'), false, hostLoader);
                targetClasses.add(inspectorCtrlClass);
            } catch (final ClassNotFoundException ignored) {
                // Optional on host builds without the Inspector palette controller class.
            }
            collectTreeCellRendererTargets();
            for (final Class<?> target : targetClasses) {
                if (instrumentation.isModifiableClass(target)) {
                    instrumentation.retransformClasses(target);
                }
            }
            if (transformer.panelSites() != 2) {
                throw new IllegalStateException(PARTS_PANEL_NOT_PATCHED_MESSAGE);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                close();
            } catch (final Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Parts tree custom object hook installation failed.", failure);
        }
    }

    @Override
    public synchronized void close() {
        bridge.close();
        if (!installed) {
            return;
        }
        installed = false;
        instrumentation.removeTransformer(transformer);
        for (final Class<?> target : targetClasses) {
            try {
                if (instrumentation.isModifiableClass(target)) {
                    instrumentation.retransformClasses(target);
                }
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        targetClasses.clear();
    }

    private void collectTreeCellRendererTargets() {
        for (final Class<?> loaded : instrumentation.getAllLoadedClasses()) {
            if (loaded.getClassLoader() == hostLoader
                    && loaded.getName().startsWith(PARTS_TREE_TABLE_PACKAGE)
                    && TreeCellRenderer.class.isAssignableFrom(loaded)
                    && !targetClasses.contains(loaded)) {
                targetClasses.add(loaded);
            }
        }
        for (final String simpleName : KNOWN_RENDERER_SIMPLE_NAMES) {
            try {
                final Class<?> candidate = Class.forName(PARTS_TREE_TABLE_PACKAGE + simpleName, false, hostLoader);
                if (TreeCellRenderer.class.isAssignableFrom(candidate) && !targetClasses.contains(candidate)) {
                    targetClasses.add(candidate);
                }
            } catch (final ClassNotFoundException ignored) {
                // Renderer class name varies across Cubism releases.
            }
        }
    }
}
