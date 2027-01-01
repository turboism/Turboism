package dev.turboism.adapter.cubism.customtree;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.adapter.cubism.optimization.RuntimeTransformerLifecycle;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntSupplier;
import javax.swing.tree.TreeCellRenderer;

/**
 * Shared {@link BatchRetransform} participant, target-class collector, and clean restoration
 * support for custom-tree bytecode hook installers.
 */
public final class CustomTreeHookInstallerSupport implements AutoCloseable {

    private static final String RETRANSFORM_UNAVAILABLE_MESSAGE = "Class retransformation is unavailable.";
    private static final int EXPECTED_PANEL_SITES = 2;

    private final Instrumentation instrumentation;
    private final ClassLoader hostLoader;
    private final CustomTreeHostProfile profile;
    private final List<String> optionalTargetOwners;
    private final Runnable installBridge;
    private final Runnable closeBridge;
    private final ClassFileTransformer transformer;
    private final IntSupplier panelSitesSupplier;
    private final String panelNotPatchedMessage;
    private final String installFailedMessage;
    private final List<Class<?>> targetClasses = new ArrayList<>();
    private boolean installed;

    /**
     * Creates hook-installer orchestration support for a custom-tree palette.
     *
     * @param instrumentation JVM instrumentation handle
     * @param hostLoader admitted Cubism host class loader
     * @param profile reviewed palette profile
     * @param optionalTargetOwners optional additional class internal names to retransform when present
     * @param installBridge bridge installation action
     * @param closeBridge bridge close action
     * @param transformer bytecode transformer to register
     * @param panelSitesSupplier supplier reporting how many panel hook sites were instrumented
     * @param panelNotPatchedMessage error message when panel site count does not match expected
     * @param installFailedMessage error message when inline weaving fails with a non-Exception throwable
     */
    public CustomTreeHookInstallerSupport(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final CustomTreeHostProfile profile,
            final List<String> optionalTargetOwners,
            final Runnable installBridge,
            final Runnable closeBridge,
            final ClassFileTransformer transformer,
            final IntSupplier panelSitesSupplier,
            final String panelNotPatchedMessage,
            final String installFailedMessage) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.optionalTargetOwners = List.copyOf(Objects.requireNonNull(optionalTargetOwners, "optionalTargetOwners"));
        this.installBridge = Objects.requireNonNull(installBridge, "installBridge");
        this.closeBridge = Objects.requireNonNull(closeBridge, "closeBridge");
        this.transformer = Objects.requireNonNull(transformer, "transformer");
        this.panelSitesSupplier = Objects.requireNonNull(panelSitesSupplier, "panelSitesSupplier");
        this.panelNotPatchedMessage = Objects.requireNonNull(panelNotPatchedMessage, "panelNotPatchedMessage");
        this.installFailedMessage = Objects.requireNonNull(installFailedMessage, "installFailedMessage");
    }

    /**
     * Installs the bridge slots and schedules or performs class retransformation.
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
                return CustomTreeHookInstallerSupport.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                CustomTreeHookInstallerSupport.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                CustomTreeHookInstallerSupport.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                CustomTreeHookInstallerSupport.this.close();
            }
        });
    }

    private synchronized List<Class<?>> prepareAndRegister() throws Exception {
        if (installed) {
            return List.of();
        }
        installBridge.run();
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        installed = true;
        targetClasses.clear();
        final Class<?> panelClass =
                HostClassCache.load(hostLoader, profile.panelOwner().replace('/', '.'), false);
        targetClasses.add(panelClass);
        for (final String optionalOwner : optionalTargetOwners) {
            try {
                final Class<?> optionalClass = HostClassCache.load(hostLoader, optionalOwner.replace('/', '.'), false);
                if (!targetClasses.contains(optionalClass)) {
                    targetClasses.add(optionalClass);
                }
            } catch (final ClassNotFoundException ignored) {
                // Optional on host builds that omit this auxiliary palette or Inspector class.
            }
        }
        collectTreeCellRendererTargets();
        return BatchRetransform.collectModifiable(instrumentation, targetClasses);
    }

    private synchronized void finishAfterRetransform() {
        if (panelSitesSupplier.getAsInt() != EXPECTED_PANEL_SITES) {
            throw new IllegalStateException(panelNotPatchedMessage);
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
            throw new IllegalStateException(installFailedMessage, failure);
        }
    }

    @Override
    public synchronized void close() {
        closeBridge.run();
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
        final String rendererPackage = profile.treeTablePrefix().replace('/', '.');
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
