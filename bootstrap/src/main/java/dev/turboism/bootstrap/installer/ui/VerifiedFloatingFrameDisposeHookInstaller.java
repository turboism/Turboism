package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.FloatingFrameDisposeNativeMethodTransformer;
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

/** Installs the exact palette-frame disposal transformer only for verified selectors. */
public final class VerifiedFloatingFrameDisposeHookInstaller implements AutoCloseable {

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedFloatingFrameDisposeHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param dispose the dispose
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedFloatingFrameDisposeHookInstaller(
            final Instrumentation instrumentation, final StaticSelector dispose, final ClassLoader hostClassLoader) {
        this(instrumentation, dispose, hostClassLoader, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param dispose the dispose
     * @param hostClassLoader the hostClassLoader
     */
    public VerifiedFloatingFrameDisposeHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector dispose,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(dispose, "dispose");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        if (dispose.kind() != StaticSelector.Kind.METHOD
                || (dispose.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException(
                    "Floating-frame dispose selector does not describe an exact instance method");
        }
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.floating-frame.dispose",
                "floating-frame dispose",
                Set.of(VerifiedHookInstallerSupport.toBinaryName(dispose.ownerInternalName())),
                () -> List.of(new FloatingFrameDisposeNativeMethodTransformer(
                        dispose.ownerInternalName(), dispose.memberName(), dispose.descriptor(), hostClassLoader)),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Floating-frame dispose retransformation is unavailable")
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
                    && "Verified floating-frame dispose hook installation failed".equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException("Verified floating-frame dispose hook installation failed", failure);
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
