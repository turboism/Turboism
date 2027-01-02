package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.mesh.NativeMeshToolSessionBridge;
import dev.turboism.adapter.cubism.modeling.ModelingToolHostProfile;
import dev.turboism.adapter.cubism.modeling.NativeModelingToolBridge;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.installer.modeling.VerifiedModelingToolHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.SelectorAdmission;
import java.util.Set;

/** Adds ordinary-tool switching after the existing mesh/document lifecycle hook is admitted. */
public final class ModelingToolHookContributor implements HookContributor {
    @Override
    public String id() {
        return "TURBOISM_MODELING_TOOL_HOOK";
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
        return Set.of("modeling-tool-lifecycle");
    }

    @Override
    public boolean admitted(HookEnvironment environment) {
        return environment.attachmentMode() == AttachmentMode.PREMAIN
                && environment.runtimeSliceAdmitted("editor-model")
                && environment
                        .runtime()
                        .map(runtime -> SelectorAdmission.authorizesModelingSelection(runtime.editorModelResolver()))
                        .orElse(false);
    }

    @Override
    public AutoCloseable install(HookEnvironment environment) {
        if (!admitted(environment)) throw new IllegalStateException("ordinary tool hook is not admitted");
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var resolver = runtime.editorModelResolver();
        final var coordinator = runtime.hostAccess().modelingToolCoordinator();
        final long generation =
                runtime.hostAccess().editorUiLifecycle().snapshot().generation();
        final Object owner = new Object();
        final var installer = new VerifiedModelingToolHookInstaller(
                environment.instrumentation(),
                environment.attachmentMode(),
                host.classLoader(),
                ModelingToolHostProfile.from(resolver),
                host.artifact(),
                () -> {
                    NativeModelingToolBridge.install(owner, coordinator);
                    NativeMeshToolSessionBridge.registerEditModeChangeListener(
                            owner, NativeModelingToolBridge::afterModeChanged);
                },
                () -> {
                    NativeMeshToolSessionBridge.unregisterEditModeChangeListener(owner);
                    NativeModelingToolBridge.uninstall(owner);
                },
                environment.loadedClasses());
        try {
            coordinator.connect(resolver, generation);
            installer.install();
            WeaveDeferral.afterWeave(() -> coordinator.lifecycleReady(generation, true));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: disconnects and closes installer before rethrow with fatal prioritized
            Throwable toThrow = failure;
            coordinator.disconnect();
            try {
                installer.close();
            } catch (RuntimeException | Error cleanup) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
            }
            throw FatalErrors.propagate(toThrow);
        }
        return () -> {
            coordinator.lifecycleReady(generation, false);
            try {
                installer.close();
            } finally {
                coordinator.disconnect();
            }
        };
    }
}
