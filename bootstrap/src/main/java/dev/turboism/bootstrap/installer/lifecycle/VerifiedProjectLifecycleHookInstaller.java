package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHostProfile;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleNativeMethodTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Installs exact model/animation file and editor-exit lifecycle transformers. */
public final class VerifiedProjectLifecycleHookInstaller implements AutoCloseable {

    private final ProjectLifecycleHostProfile profile;
    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;
    private NativeProjectLifecycleBridge bridge;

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
        this(
                instrumentation,
                hostClassLoader,
                profile,
                Objects.requireNonNull(projectFiles, "projectFiles"),
                Objects.requireNonNull(editor, "editor"),
                loadedClasses,
                true);
    }

    /**
     * Creates an installer for early ({@code HOST_RESOLVED}) transformer installation without
     * publishing the native bridge until
     * {@link #bind(ProjectFileLifecycleCoordinator, EditorLifecycleCoordinator)} runs.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     */
    public VerifiedProjectLifecycleHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final ProjectLifecycleHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        this(instrumentation, hostClassLoader, profile, null, null, loadedClasses, false);
    }

    private VerifiedProjectLifecycleHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final ProjectLifecycleHostProfile profile,
            final ProjectFileLifecycleCoordinator projectFiles,
            final EditorLifecycleCoordinator editor,
            final LoadedClassIndex loadedClasses,
            final boolean bindOnInstall) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final ProjectLifecycleHostProfile reviewed = Objects.requireNonNull(profile, "profile");
        this.profile = reviewed;
        final ProjectLifecycleNativeMethodTransformer transformer =
                new ProjectLifecycleNativeMethodTransformer(reviewed.bindings(), hostClassLoader);
        final Set<String> targetClassNames = reviewed.bindings().stream()
                .map(binding -> VerifiedHookInstallerSupport.toBinaryName(binding.ownerInternalName()))
                .collect(Collectors.toUnmodifiableSet());
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.project-lifecycle",
                "project lifecycle",
                targetClassNames,
                () -> List.of(transformer),
                bindOnInstall ? () -> bind(projectFiles, editor) : () -> {},
                this::uninstallBridge,
                retransformed -> {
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
                },
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Publishes the native project-lifecycle bridge once the runtime coordinators are available.
     *
     * @param projectFiles the runtime project-file lifecycle coordinator
     * @param editor the runtime editor lifecycle coordinator
     */
    public synchronized void bind(
            final ProjectFileLifecycleCoordinator projectFiles, final EditorLifecycleCoordinator editor) {
        final NativeProjectLifecycleBridge next = new NativeProjectLifecycleBridge(
                Objects.requireNonNull(projectFiles, "projectFiles"),
                Objects.requireNonNull(editor, "editor"),
                profile.hostVersion());
        this.bridge = next;
        NativeProjectLifecycleBridge.install(next);
    }

    private synchronized void uninstallBridge() {
        final NativeProjectLifecycleBridge active = this.bridge;
        if (active != null) {
            this.bridge = null;
            NativeProjectLifecycleBridge.uninstall(active);
        }
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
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
