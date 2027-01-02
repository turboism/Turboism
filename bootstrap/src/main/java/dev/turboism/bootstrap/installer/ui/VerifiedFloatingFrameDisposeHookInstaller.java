package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.FloatingFrameDisposeNativeMethodTransformer;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.StaticSelector;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Installs the exact palette-frame disposal transformer only for verified selectors. */
public final class VerifiedFloatingFrameDisposeHookInstaller implements AutoCloseable {

    private final HookInstallSession session;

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
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(VerifiedHookInstallerSupport.toBinaryName(dispose.ownerInternalName())))
                .loadedClasses(loadedClasses)
                .transformerFactory(() -> List.of(new FloatingFrameDisposeNativeMethodTransformer(
                        dispose.ownerInternalName(), dispose.memberName(), dispose.descriptor(), hostClassLoader)))
                .retransformUnavailableMessage("Floating-frame dispose retransformation is unavailable")
                .installFailureMessage("Verified floating-frame dispose hook installation failed")
                .build();
    }

    /** Executes {@code install}. */
    public void install() {
        session.installWrapped();
    }

    @Override
    public void close() {
        session.close();
    }
}
