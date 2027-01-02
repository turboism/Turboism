package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.editor.history.SwingUndoBridge;
import dev.turboism.adapter.cubism.editor.history.VerifiedSwingUndoHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.Optional;
import java.util.Set;

/**
 * Declarative contributor for the verified event-driven Swing {@code UndoManager} hook.
 *
 * <p>Resolves the {@code editor-swing-history} verification slice from the runtime's admitted
 * {@code editor-model} resolver, installs the bytecode hook in {@link Phase#RUNTIME_STARTED}, and
 * restores the original bytecode on process exit.</p>
 */
public final class SwingUndoHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_SWING_UNDO_HOOK";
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
        return Set.of("swing-undo-ingress");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.runtimeSliceAdmitted("editor-model");
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final Optional<VerifiedMemberResolver> swingResolver =
                EditorSwingHistorySliceLoader.resolveFor(runtime.editorModelResolver());
        if (swingResolver.isEmpty()) {
            NativeOptimizationHookContributor.log(
                    environment, "TURBOISM_SWING_UNDO_HOOK installation=SKIPPED reason=slice-unavailable");
            return () -> {};
        }
        VerifiedSwingUndoHookInstaller installer = null;
        try {
            installer = VerifiedSwingUndoHookInstaller.fromVerifiedResolver(
                    environment.instrumentation(), swingResolver.orElseThrow(), host.classLoader(), host.artifact());
            installer.install(SwingUndoBridge.ingress());
            final VerifiedSwingUndoHookInstaller installed = installer;
            WeaveDeferral.afterWeave(() -> NativeOptimizationHookContributor.log(
                    environment,
                    "TURBOISM_SWING_UNDO_HOOK installation=COMPLETE retransformed="
                            + String.join(",", installed.retransformedClassNames())));
            return () -> {
                SwingUndoBridge.unbind();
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
                    "Turboism Swing undo hook disabled safely: "
                            + toThrow.getClass().getName());
            throw new IllegalStateException("Swing undo hook installation failed", toThrow);
        }
    }
}
