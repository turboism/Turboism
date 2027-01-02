package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.editor.history.NativeUndoManagerBridge;
import dev.turboism.adapter.cubism.editor.history.VerifiedNativeUndoManagerHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Set;

/**
 * Declarative contributor for the verified all-instance {@code CUndoManager} observation hook.
 *
 * <p>Installs in {@link Phase#RUNTIME_STARTED} using the runtime's verified {@code editor-model}
 * resolver and restores the original bytecode on process exit.</p>
 */
public final class NativeUndoManagerHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_NATIVE_UNDO_MANAGER_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public boolean defersWeave() {
        return true;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public Set<String> runtimeHookIds() {
        return Set.of("native-undo-manager");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.runtimeSliceAdmitted("editor-model");
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        VerifiedNativeUndoManagerHookInstaller installer = null;
        try {
            installer = VerifiedNativeUndoManagerHookInstaller.fromVerifiedResolver(
                    environment.instrumentation(), runtime.editorModelResolver(), host.classLoader(), host.artifact());
            installer.install(NativeUndoManagerBridge.vetoIngress(), NativeUndoManagerBridge.observeIngress());
            final VerifiedNativeUndoManagerHookInstaller installed = installer;
            WeaveDeferral.afterWeave(() -> NativeOptimizationHookContributor.log(
                    environment,
                    "TURBOISM_NATIVE_UNDO_MANAGER_HOOK installation=COMPLETE retransformed="
                            + String.join(",", installed.retransformedClassNames())));
            return () -> {
                NativeUndoManagerBridge.unbind();
                installed.close();
            };
        } catch (final Throwable failure) {
            // @containment-exempt: closes installer before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            if (installer != null) {
                try {
                    installer.close();
                } catch (final Throwable cleanupFailure) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            FatalErrors.rethrowIfFatal(toThrow);
            NativeOptimizationHookContributor.log(
                    environment,
                    "Turboism native CUndoManager hook disabled safely: "
                            + toThrow.getClass().getName());
            throw new IllegalStateException("Native CUndoManager hook installation failed", toThrow);
        }
    }
}
