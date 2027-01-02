package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.editor.history.NativeEditBeginBridge;
import dev.turboism.adapter.cubism.editor.history.VerifiedNativeEditBeginHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;

/**
 * Declarative contributor for the verified native edit-begin hook. It needs
 * the runtime's verified editor-model resolver, so it installs in
 * {@link Phase#RUNTIME_STARTED} and closes on the process-exit path with the
 * {@code cleanup=COMPLETE} protocol line.
 */
public final class NativeEditBeginHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_NATIVE_EDIT_BEGIN_HOOK";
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
    public java.util.Set<String> runtimeHookIds() {
        return java.util.Set.of("native-edit-begin");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.runtimeSliceAdmitted("editor-model");
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        VerifiedNativeEditBeginHookInstaller installer = null;
        try {
            installer = VerifiedNativeEditBeginHookInstaller.fromVerifiedResolver(
                    environment.instrumentation(), runtime.editorModelResolver(), host.classLoader(), host.artifact());
            installer.install(NativeEditBeginBridge.ingress());
            final VerifiedNativeEditBeginHookInstaller installed = installer;
            WeaveDeferral.afterWeave(() -> NativeOptimizationHookContributor.log(
                    environment,
                    "TURBOISM_NATIVE_EDIT_BEGIN_HOOK installation=COMPLETE retransformed="
                            + String.join(",", installed.retransformedClassNames())));
            return () -> {
                NativeEditBeginBridge.unbind();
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
                    "Turboism native edit entry hook disabled safely: "
                            + toThrow.getClass().getName());
            throw new IllegalStateException("Native edit entry hook installation failed", toThrow);
        }
    }
}
