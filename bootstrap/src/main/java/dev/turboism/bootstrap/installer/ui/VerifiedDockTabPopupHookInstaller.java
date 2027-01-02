package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.DockTabPopupNativeMethodTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Installs the exact-version dock-tab popup transformer and removes it reversibly. */
public final class VerifiedDockTabPopupHookInstaller implements AutoCloseable {

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedDockTabPopupHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param operation the operation
     * @param paletteField the paletteField
     * @param menuAppend the menuAppend
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedDockTabPopupHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector operation,
            final StaticSelector paletteField,
            final StaticSelector menuAppend,
            final ClassLoader hostClassLoader) {
        this(instrumentation, operation, paletteField, menuAppend, hostClassLoader, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param operation the operation
     * @param paletteField the paletteField
     * @param menuAppend the menuAppend
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedDockTabPopupHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector operation,
            final StaticSelector paletteField,
            final StaticSelector menuAppend,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(paletteField, "paletteField");
        Objects.requireNonNull(menuAppend, "menuAppend");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (operation.kind() != StaticSelector.Kind.METHOD
                || paletteField.kind() != StaticSelector.Kind.FIELD
                || menuAppend.kind() != StaticSelector.Kind.METHOD
                || !operation.ownerInternalName().equals(paletteField.ownerInternalName())
                || (operation.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (paletteField.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (menuAppend.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Dock-tab popup selectors do not describe exact instance members");
        }
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.dock-tab-popup",
                "dock-tab popup",
                Set.of(VerifiedHookInstallerSupport.toBinaryName(operation.ownerInternalName())),
                () -> List.of(new DockTabPopupNativeMethodTransformer(
                        operation.ownerInternalName(),
                        operation.memberName(),
                        operation.descriptor(),
                        hostClassLoader,
                        menuAppend.ownerInternalName(),
                        menuAppend.memberName(),
                        menuAppend.descriptor(),
                        paletteField.memberName(),
                        paletteField.descriptor())),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Dock-tab popup retransformation is unavailable")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /** Executes {@code install}. */
    public synchronized void install() {
        if (handle != null) {
            return;
        }
        try {
            final var attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                handle = ok.hook();
            }
        } catch (Exception failure) {
            if (failure instanceof IllegalStateException ise
                    && "Verified dock-tab popup hook installation failed".equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException("Verified dock-tab popup hook installation failed", failure);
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
