package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.ParameterPointContextMenuNativeMethodTransformer;
import dev.turboism.adapter.cubism.profile.ParameterPointContextMenuHostProfile;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Reversible exact-version Q-menu show hooks. */
public final class VerifiedParameterPointContextMenuHookInstaller implements AutoCloseable {

    private final HookInstallSession session;

    /**
     * Creates a new {@code VerifiedParameterPointContextMenuHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param bindings the bindings
     * @param loader the loader
     */
    public VerifiedParameterPointContextMenuHookInstaller(
            final Instrumentation instrumentation,
            final List<ParameterPointContextMenuHostProfile.Binding> bindings,
            final ClassLoader loader) {
        this(instrumentation, bindings, loader, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install and on restore
     * @param instrumentation the instrumentation
     * @param bindings the bindings
     * @param loader the loader
     */
    public VerifiedParameterPointContextMenuHookInstaller(
            final Instrumentation instrumentation,
            final List<ParameterPointContextMenuHostProfile.Binding> bindings,
            final ClassLoader loader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final List<ParameterPointContextMenuHostProfile.Binding> verifiedBindings =
                List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        Objects.requireNonNull(loader, "loader");
        if (verifiedBindings.isEmpty()) {
            throw new IllegalArgumentException("parameter-point context-menu bindings must not be empty");
        }
        final Set<String> targetClassNames = new LinkedHashSet<>();
        for (final ParameterPointContextMenuHostProfile.Binding binding : verifiedBindings) {
            targetClassNames.add(VerifiedHookInstallerSupport.toBinaryName(binding.owner()));
        }
        this.session = HookInstallSession.builder(instrumentation, loader, targetClassNames)
                .loadedClasses(loadedClasses)
                .transformerFactory(() -> verifiedBindings.stream()
                        .<ClassFileTransformer>map(binding -> new ParameterPointContextMenuNativeMethodTransformer(
                                binding.owner(), binding.method(), binding.descriptor(), binding.menuGetter(), loader))
                        .toList())
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("Parameter-point context-menu retransformation is unavailable")
                .installFailureMessage("Verified parameter-point context-menu hook installation failed")
                .restoreFailureMessage("Verified parameter-point context-menu hook restoration failed")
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
