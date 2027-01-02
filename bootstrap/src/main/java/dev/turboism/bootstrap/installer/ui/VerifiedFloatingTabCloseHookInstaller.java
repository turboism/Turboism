package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.FloatingTabCloseNativeMethodTransformer;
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

/** Installs the exact floating-tab close interception transformer for verified selectors. */
public final class VerifiedFloatingTabCloseHookInstaller implements AutoCloseable {

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedFloatingTabCloseHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param operation the operation
     * @param paletteField the paletteField
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedFloatingTabCloseHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector operation,
            final StaticSelector paletteField,
            final ClassLoader hostClassLoader) {
        this(instrumentation, operation, paletteField, hostClassLoader, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param operation the operation
     * @param paletteField the paletteField
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedFloatingTabCloseHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector operation,
            final StaticSelector paletteField,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(paletteField, "paletteField");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (operation.kind() != StaticSelector.Kind.METHOD
                || paletteField.kind() != StaticSelector.Kind.FIELD
                || !operation.ownerInternalName().equals(paletteField.ownerInternalName())
                || (operation.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (paletteField.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Floating-tab close selectors do not describe exact instance members");
        }
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.floating-tab-close",
                "floating-tab close",
                Set.of(VerifiedHookInstallerSupport.toBinaryName(operation.ownerInternalName())),
                () -> List.of(new FloatingTabCloseNativeMethodTransformer(
                        operation.ownerInternalName(),
                        operation.memberName(),
                        operation.descriptor(),
                        paletteField.memberName(),
                        paletteField.descriptor(),
                        hostClassLoader)),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Floating-tab close retransformation is unavailable")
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
                    && "Verified floating-tab close hook installation failed".equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException("Verified floating-tab close hook installation failed", failure);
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
