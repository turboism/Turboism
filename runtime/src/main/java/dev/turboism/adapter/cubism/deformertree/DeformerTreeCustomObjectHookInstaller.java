package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.tree.TreeCellRenderer;

/**
 * Installs and cleanly restores the bytecode hook backing Deformer tree custom objects.
 */
public final class DeformerTreeCustomObjectHookInstaller implements AutoCloseable {

    private static final String RETRANSFORM_UNAVAILABLE_MESSAGE = "Class retransformation is unavailable.";
    private static final String DEFORMER_PANEL_NOT_PATCHED_MESSAGE =
            "Deformer palette controller was not patched for custom objects.";

    private final Instrumentation instrumentation;
    private final ClassLoader hostLoader;
    private final DeformerTreeCustomObjectHostProfile profile;
    private final DeformerTreeCustomObjectBridge bridge;
    private final DeformerTreeCustomObjectTransformer transformer;
    private final List<Class<?>> targetClasses = new ArrayList<>();
    private boolean installed;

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
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.bridge = new DeformerTreeCustomObjectBridge(hostLoader, coordinator, profile);
        this.transformer = new DeformerTreeCustomObjectTransformer(hostLoader, profile);
    }

    /**
     * Installs the bridge slots and retransforms the Deformer palette targets.
     *
     * @throws Exception when bridge slot installation or class retransformation fails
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
                return DeformerTreeCustomObjectHookInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                DeformerTreeCustomObjectHookInstaller.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                DeformerTreeCustomObjectHookInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                DeformerTreeCustomObjectHookInstaller.this.close();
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
                HostClassCache.load(hostLoader, profile.deformerPanelOwner().replace('/', '.'), false);
        targetClasses.add(panelClass);
        collectTreeCellRendererTargets();
        return BatchRetransform.collectModifiable(instrumentation, targetClasses);
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.panelSites() != 2) {
            throw new IllegalStateException(DEFORMER_PANEL_NOT_PATCHED_MESSAGE);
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
            throw new IllegalStateException("Deformer tree custom object hook installation failed.", failure);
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
        final String rendererPackage = profile.deformerTreeTablePrefix().replace('/', '.');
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
