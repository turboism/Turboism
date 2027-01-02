package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.ParameterPointContextMenuNativeMethodTransformer;
import dev.turboism.adapter.cubism.profile.ParameterPointContextMenuHostProfile;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Reversible exact-version Q-menu show hooks. */
public final class VerifiedParameterPointContextMenuHookInstaller implements AutoCloseable {

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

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
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.parameter-point-context-menu",
                "parameter-point context-menu",
                targetClassNames,
                () -> verifiedBindings.stream()
                        .<ClassFileTransformer>map(binding -> new ParameterPointContextMenuNativeMethodTransformer(
                                binding.owner(), binding.method(), binding.descriptor(), binding.menuGetter(), loader))
                        .toList(),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Parameter-point context-menu retransformation is unavailable")
                        .restoreFailureMessage("Verified parameter-point context-menu hook restoration failed")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, loader, loadedClasses);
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
                    && "Verified parameter-point context-menu hook installation failed".equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException("Verified parameter-point context-menu hook installation failed", failure);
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
