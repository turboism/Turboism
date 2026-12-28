package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.core.reflect.HostClassCache;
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
        this.bridge = new PartsTreeCustomObjectBridge(hostLoader, coordinator, profile);
        this.transformer = new PartsTreeCustomObjectTransformer(hostLoader, profile);
    }

    /**
     * Installs the bridge slots and retransforms the Parts palette targets.
     *
     * @throws java.lang.Exception if installation or retransformation fails
     */
    public synchronized void install() throws Exception {
        if (installed) {
            return;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(RETRANSFORM_UNAVAILABLE_MESSAGE);
        }
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return PartsTreeCustomObjectHookInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                PartsTreeCustomObjectHookInstaller.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                PartsTreeCustomObjectHookInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                PartsTreeCustomObjectHookInstaller.this.close();
            }
        });
    }

    private synchronized List<Class<?>> prepareAndRegister() throws Exception {
        if (installed) {
            return List.of();
        }
        bridge.install();
        instrumentation.addTransformer(transformer, true);
        installed = true;
        targetClasses.clear();
        final Class<?> panelClass =
                HostClassCache.load(hostLoader, profile.partsPanelOwner().replace('/', '.'), false);
        targetClasses.add(panelClass);
        if (profile.partsTableModelOwner() != null) {
            try {
                final Class<?> tableModelClass = HostClassCache.load(
                        hostLoader, profile.partsTableModelOwner().replace('/', '.'), false);
                targetClasses.add(tableModelClass);
            } catch (final ClassNotFoundException ignored) {
                // Optional on host builds without the separate Parts table-model class.
            }
        }
        try {
            final Class<?> inspectorCtrlClass =
                    HostClassCache.load(hostLoader, profile.inspectorCtrlOwner().replace('/', '.'), false);
            targetClasses.add(inspectorCtrlClass);
        } catch (final ClassNotFoundException ignored) {
            // Optional on host builds without the Inspector palette controller class.
        }
        collectTreeCellRendererTargets();
        return BatchRetransform.collectModifiable(instrumentation, targetClasses);
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.panelSites() != 2) {
            throw new IllegalStateException(PARTS_PANEL_NOT_PATCHED_MESSAGE);
        }
    }

    private synchronized void weaveInline() throws Exception {
        try {
            final List<Class<?>> targets = prepareAndRegister();
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
            finishAfterRetransform();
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
        final List<Class<?>> restore = List.copyOf(targetClasses);
        targetClasses.clear();
        BatchRetransform.restoreBestEffortOrDefer(instrumentation, restore);
    }

    private void collectTreeCellRendererTargets() {
        final String rendererPackage = profile.partsTreeTablePrefix().replace('/', '.');
        for (final Class<?> loaded : LoadedClassIndex.snapshot(instrumentation)
                .select(
                        hostLoader,
                        candidate -> candidate.getName().startsWith(rendererPackage)
                                && TreeCellRenderer.class.isAssignableFrom(candidate))) {
            if (!targetClasses.contains(loaded)) {
                targetClasses.add(loaded);
            }
        }
        try {
            final Class<?> candidate = HostClassCache.load(
                    hostLoader, profile.treeCellRendererClass().replace('/', '.'), false);
            if (TreeCellRenderer.class.isAssignableFrom(candidate) && !targetClasses.contains(candidate)) {
                targetClasses.add(candidate);
            }
        } catch (final ClassNotFoundException ignored) {
            // The reviewed renderer can be absent when the host omits the optional tree renderer.
        }
    }
}
