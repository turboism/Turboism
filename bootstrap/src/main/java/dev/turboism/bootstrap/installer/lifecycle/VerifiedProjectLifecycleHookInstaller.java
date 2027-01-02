package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHostProfile;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleNativeMethodTransformer;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Installs exact model/animation file and editor-exit lifecycle transformers. */
public final class VerifiedProjectLifecycleHookInstaller implements AutoCloseable {

    private final HookInstallSession session;

    /**
     * Creates a new {@code VerifiedProjectLifecycleHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param projectFiles the projectFiles
     * @param editor the editor
     */
    public VerifiedProjectLifecycleHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final ProjectLifecycleHostProfile profile,
            final ProjectFileLifecycleCoordinator projectFiles,
            final EditorLifecycleCoordinator editor) {
        this(instrumentation, hostClassLoader, profile, projectFiles, editor, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param projectFiles the projectFiles
     * @param editor the editor
     */
    public VerifiedProjectLifecycleHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final ProjectLifecycleHostProfile profile,
            final ProjectFileLifecycleCoordinator projectFiles,
            final EditorLifecycleCoordinator editor,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final ProjectLifecycleHostProfile reviewed = Objects.requireNonNull(profile, "profile");
        final ProjectLifecycleNativeMethodTransformer transformer =
                new ProjectLifecycleNativeMethodTransformer(reviewed.bindings(), hostClassLoader);
        final NativeProjectLifecycleBridge bridge = new NativeProjectLifecycleBridge(
                Objects.requireNonNull(projectFiles, "projectFiles"),
                Objects.requireNonNull(editor, "editor"),
                reviewed.hostVersion());
        final Set<String> targetClassNames = reviewed.bindings().stream()
                .map(binding -> VerifiedHookInstallerSupport.toBinaryName(binding.ownerInternalName()))
                .collect(Collectors.toUnmodifiableSet());
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, targetClassNames)
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> NativeProjectLifecycleBridge.install(bridge),
                        () -> NativeProjectLifecycleBridge.uninstall(bridge))
                .afterRetransform(retransformed -> {
                    final Set<String> seenLoaded = new HashSet<>();
                    for (final Class<?> type : retransformed) {
                        seenLoaded.add(type.getName());
                    }
                    RuntimeDiagnostics.info(
                            "lifecycle",
                            "Installed verified lifecycle hooks; retransformed=" + retransformed.size()
                                    + " targets=" + targetClassNames
                                    + " notYetLoaded="
                                    + targetClassNames.stream()
                                            .filter(name -> !seenLoaded.contains(name))
                                            .collect(Collectors.toUnmodifiableSet()));
                })
                .build();
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public void install() throws Exception {
        session.install();
    }

    @Override
    public void close() {
        session.close();
    }
}
