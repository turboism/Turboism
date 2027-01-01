package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import dev.turboism.adapter.cubism.mesh.MeshMirrorNativeMethodTransformer;
import dev.turboism.adapter.cubism.mesh.NativeMeshMirrorBridge;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService;
import dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeFactory;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.TurboismAgent;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Owns the exact reviewed mesh-mirror transformer and its two-phase lifecycle. */
public final class VerifiedMeshMirrorHookInstaller implements AutoCloseable {
    private static final Admission ADMISSION = new Admission("cubism.mesh.mirror", PolicyCheck.SKIP, JvmCheck.ANY);

    /** Active premain installer reference shared between the contributor and agent failure cleanup. */
    public static final AtomicReference<AutoCloseable> CURRENT = TurboismAgent.PremainMirrorHookSlots.MESH_MIRROR;

    /**
     * Closes {@code candidate} if it is still the active premain installer.
     *
     * @param candidate the candidate
     */
    public static void closeCurrent(final VerifiedMeshMirrorHookInstaller candidate) {
        if (candidate == null || !CURRENT.compareAndSet(candidate, null)) {
            return;
        }
        candidate.close();
    }

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private RuntimeMeshMirrorAxisService axis;
    private RuntimeMeshEditUiService ui;
    private final MeshMirrorNativeMethodTransformer transformer;
    private final ClassFileTransformer registeredTransformer;
    private final String[] targetClassNames;
    private final java.util.Set<String> targetInternalNames;
    private final Consumer<String> diagnostic;
    private final LoadedClassIndex loadedClasses;
    private final List<String> diagnostics = new ArrayList<>();
    private dev.turboism.sdk.plugin.Registration contributionObserver;
    private final Object lifecycleLock = new Object();
    private volatile ClassLoader expectedHostLoader;
    private VerifiedInstall<String> handle;
    private boolean installed;
    private boolean bound;
    private boolean closed;

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final MeshMirrorHostProfile profile) {
        this(instrumentation, hostClassLoader, null, null, null, profile, ignored -> {});
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     * @param diagnostic the diagnostic
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile,
            final Consumer<String> diagnostic) {
        this(instrumentation, hostClassLoader, null, axis, ui, profile, diagnostic);
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile) {
        this(instrumentation, hostClassLoader, null, axis, ui, profile, ignored -> {});
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param profile the profile
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final MeshMirrorHostProfile profile) {
        this(instrumentation, hostClassLoader, hostArtifact, null, null, profile, ignored -> {});
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile) {
        this(instrumentation, hostClassLoader, hostArtifact, axis, ui, profile, ignored -> {});
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     * @param diagnostic the diagnostic
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile,
            final Consumer<String> diagnostic) {
        this(instrumentation, hostClassLoader, hostArtifact, axis, ui, profile, java.util.Set.of(), diagnostic);
    }

    /**
     * Creates a new {@code VerifiedMeshMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     * @param targetOwners the targetOwners
     * @param diagnostic the diagnostic
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic) {
        this(instrumentation, hostClassLoader, hostArtifact, axis, ui, profile, targetOwners, diagnostic, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param axis the axis
     * @param ui the ui
     * @param profile the profile
     * @param targetOwners the targetOwners
     * @param diagnostic the diagnostic
     */
    public VerifiedMeshMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final RuntimeMeshMirrorAxisService axis,
            final RuntimeMeshEditUiService ui,
            final MeshMirrorHostProfile profile,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic,
            final LoadedClassIndex loadedClasses) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostClassLoader = hostClassLoader;
        this.axis = axis;
        this.ui = ui;
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.loadedClasses = loadedClasses;
        this.transformer = new MeshMirrorNativeMethodTransformer(
                profile,
                hostClassLoader,
                hostArtifact == null ? null : hostArtifact.toAbsolutePath().normalize(),
                null,
                instrumentation,
                targetOwners,
                this::report);
        // Every owner the transformer may rewrite must be listed here, or a preloaded
        // target would go undetected and cleanup would leave it rewritten.
        final List<String> targets = new ArrayList<>(List.of(
                VerifiedHookInstallerSupport.toBinaryName(profile.meshEditorOwner()),
                VerifiedHookInstallerSupport.toBinaryName(profile.mirrorWidgetOwner())));
        final List<String> internalTargets = new ArrayList<>(
                List.of(MeshMirrorHostProfile.INPUT_OWNER, profile.meshEditorOwner(), profile.mirrorWidgetOwner()));
        if (targetOwners.contains(MeshMirrorHostProfile.INPUT_OWNER)) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(MeshMirrorHostProfile.INPUT_OWNER));
        }
        if (profile.mirrorAxisDrawOwner() != null) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(profile.mirrorAxisDrawOwner()));
            internalTargets.add(profile.mirrorAxisDrawOwner());
        }
        final MeshMirrorHostProfile.LegacyAxisDraw legacyAxisDraw = profile.legacyAxisDraw();
        if (legacyAxisDraw != null) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(legacyAxisDraw.enclosingOwner()));
            internalTargets.add(legacyAxisDraw.enclosingOwner());
        }
        final MeshMirrorHostProfile.SelectedPointMove move = profile.selectedPointMove();
        if (move != null) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(move.owner()));
            internalTargets.add(move.owner());
        }
        final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
        if (linked != null) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(linked.pointActionOwner()));
            targets.add(VerifiedHookInstallerSupport.toBinaryName(linked.edgeActionOwner()));
            targets.add(VerifiedHookInstallerSupport.toBinaryName(linked.eraserActionOwner()));
            internalTargets.add(linked.pointActionOwner());
            internalTargets.add(linked.edgeActionOwner());
            internalTargets.add(linked.eraserActionOwner());
        }
        this.targetClassNames = targets.toArray(new String[0]);
        this.targetInternalNames = java.util.Set.copyOf(internalTargets);
        this.expectedHostLoader = hostClassLoader;
        final Set<String> requiredInternalNames = targets.stream()
                .map(name -> name.replace('.', '/'))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.registeredTransformer = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] classfileBuffer)
                    throws IllegalClassFormatException {
                final boolean isLazyTargetLoad = classBeingRedefined == null
                        && className != null
                        && requiredInternalNames.contains(className)
                        && isAdmittedOrExpectedLoader(loader);
                final byte[] result;
                try {
                    result = transformer.transform(
                            module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (isLazyTargetLoad) {
                        closeQuietlyOnLazyFailure();
                    }
                    if (failure instanceof IllegalClassFormatException icfe) {
                        throw icfe;
                    }
                    if (failure instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException("mesh mirror lazy transform failed for " + className, failure);
                }
                if (isLazyTargetLoad && result == null && !closed) {
                    closeQuietlyOnLazyFailure();
                }
                return result;
            }
        };
    }

    private boolean isAdmittedOrExpectedLoader(final ClassLoader loader) {
        if (loader == null) {
            return false;
        }
        final ClassLoader admitted = transformer.admittedClassLoader();
        if (admitted != null) {
            return loader == admitted;
        }
        final ClassLoader expected = expectedHostLoader;
        return expected == null || loader == expected;
    }

    private void closeQuietlyOnLazyFailure() {
        try {
            close();
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    /** Installs the transformer before runtime/plugin startup; it intentionally stays unbound. */
    public void install() {
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("mesh mirror hook installer is closed");
            if (installed) return;
            try {
                if (!instrumentation.isRetransformClassesSupported()) {
                    throw new IllegalStateException("mesh mirror retransform is not supported");
                }
                rejectLoadedTargets();
                final WeaveSpec<String> spec = new WeaveSpec<>(
                        ADMISSION,
                        "mesh mirror",
                        ctx -> Optional.of("mesh-mirror"),
                        new WeavePlan<>(
                                (ignored, source) -> List.of(WeaveTarget.registeredOnlyInternalNames(
                                        registeredTransformer, targetInternalNames)),
                                WeavePlan.PostCheck.NONE),
                        BridgeFactory.none(),
                        WeaveEffects.none(),
                        WeaveSpec.Options.builder()
                                .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                                .lenientRemoval(false)
                                .retransformUnavailableMessage("mesh mirror retransform is not supported")
                                .build());
                final ClassLoader contextLoader = hostClassLoader != null
                        ? hostClassLoader
                        : VerifiedMeshMirrorHookInstaller.class.getClassLoader();
                final InstallContext context =
                        InstallContext.withoutArtifact(instrumentation, contextLoader, loadedClasses);
                final var attempt = VerifiedInstall.install(spec, context);
                if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                    handle = ok.hook();
                }
                installed = true;
                report("MESH_MIRROR_DIAG stage=TRANSFORMER_REGISTERED");
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                rollback();
                closed = true;
                throw new IllegalStateException("mesh mirror hook installation failed", failure);
            }
        }
    }

    /**
     * Verifies already-loaded targets were transformed and statically verifies unloaded targets
     * without forcing class loading.
     */
    public void defineLazyTargets() {
        defineLazyTargets(hostClassLoader, null);
    }

    /**
     * Executes {@code defineLazyTargets}.
     *
     * @param locatedHostLoader the locatedHostLoader
     */
    public void defineLazyTargets(final ClassLoader locatedHostLoader) {
        defineLazyTargets(locatedHostLoader, null);
    }

    /**
     * Verifies already-loaded targets were transformed and statically verifies unloaded targets
     * against {@code hostArtifact} (when supplied) without forcing class loading.
     *
     * @param locatedHostLoader the locatedHostLoader
     * @param hostArtifact optional Cubism JAR path for static verification of unloaded targets
     */
    public void defineLazyTargets(final ClassLoader locatedHostLoader, final Path hostArtifact) {
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("mesh mirror hook installer is closed");
            if (!installed) throw new IllegalStateException("mesh mirror transformer is not installed");
            final ClassLoader admitted = transformer.admittedClassLoader();
            if (admitted != null && locatedHostLoader != null && admitted != locatedHostLoader) {
                throw new IllegalStateException("mesh mirror runtime loader differs from the transformed host");
            }
            final ClassLoader loader = admitted == null ? locatedHostLoader : admitted;
            if (loader == null) throw new IllegalStateException("mesh mirror host loader is not admitted");
            this.expectedHostLoader = loader;
            final LoadedClassIndex loadedIndex = LoadedClassIndex.snapshot(instrumentation);
            final Set<String> transformed = transformer.transformedOwners();
            for (final String target : targetClassNames) {
                final String internalName = target.replace('.', '/');
                final Class<?> loaded = findLoadedTarget(loadedIndex, loader, target);
                if (loaded != null) {
                    if (loaded.getClassLoader() != loader) {
                        throw new IllegalStateException("mesh mirror lazy target loader mismatch: " + target);
                    }
                    if (!transformed.contains(internalName)) {
                        throw new IllegalStateException("mesh mirror required target was not transformed: " + target);
                    }
                } else if (!staticTargetExists(loader, hostArtifact, internalName)) {
                    throw new IllegalStateException("mesh mirror lazy target definition failed: " + target);
                }
            }
        }
    }

    private static Class<?> findLoadedTarget(
            final LoadedClassIndex loadedIndex, final ClassLoader expectedLoader, final String binaryName) {
        final List<Class<?>> onExpected = loadedIndex.select(List.of(binaryName), expectedLoader);
        if (!onExpected.isEmpty()) {
            return onExpected.get(0);
        }
        for (final Class<?> candidate : loadedIndex.all()) {
            if (candidate != null && binaryName.equals(candidate.getName())) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean staticTargetExists(
            final ClassLoader loader, final Path hostArtifact, final String internalName) {
        final String entryName = internalName + ".class";
        if (hostArtifact != null) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(hostArtifact)) {
                return handle.jar().getJarEntry(entryName) != null;
            } catch (final IOException failure) {
                throw new IllegalStateException(
                        "mesh mirror static artifact verification failed for " + internalName, failure);
            }
        }
        return loader.getResource(entryName) != null;
    }

    /** Binds runtime services to this already-installed transformer exactly once. */
    public void bind() {
        bind(axis, ui);
    }

    /**
     * Executes {@code bind}.
     *
     * @param axis the axis
     * @param ui the ui
     */
    public void bind(final RuntimeMeshMirrorAxisService axis, final RuntimeMeshEditUiService ui) {
        Objects.requireNonNull(axis, "axis");
        Objects.requireNonNull(ui, "ui");
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("mesh mirror hook installer is closed");
            if (!installed) throw new IllegalStateException("mesh mirror transformer is not installed");
            if (bound) return;
            this.axis = axis;
            this.ui = ui;
            try {
                NativeMeshMirrorBridge.diagnostics(this::report);
                contributionObserver = observeContribution(ui);
                NativeMeshMirrorBridge.install(axis, ui, true);
                bound = true;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (contributionObserver != null) {
                    contributionObserver.close();
                    contributionObserver = null;
                }
                throw new IllegalStateException("mesh mirror runtime binding failed", failure);
            }
        }
    }

    private dev.turboism.sdk.plugin.Registration observeContribution(final RuntimeMeshEditUiService service) {
        return service.observeContribution(available -> {
            if (available) NativeMeshMirrorBridge.replayPendingAttach();
            else if (isBound()) close();
        });
    }

    /**
     * Executes {@code isInstalled}.
     *
     * @return the result
     */
    public boolean isInstalled() {
        synchronized (lifecycleLock) {
            return installed;
        }
    }

    /**
     * Executes {@code isBound}.
     *
     * @return the result
     */
    public boolean isBound() {
        synchronized (lifecycleLock) {
            return bound;
        }
    }

    /**
     * Executes {@code transformerClassLoader}.
     *
     * @return the result
     */
    public ClassLoader transformerClassLoader() {
        return transformer.admittedClassLoader();
    }

    /**
     * Executes {@code diagnostics}.
     *
     * @return the result
     */
    public List<String> diagnostics() {
        return List.copyOf(diagnostics);
    }

    /**
     * Executes {@code transformerOutcome}.
     *
     * @return the result
     */
    public MeshMirrorNativeMethodTransformer.Outcome transformerOutcome() {
        return transformer.outcome();
    }

    /**
     * Executes {@code ownedTargetCount}.
     *
     * @return the result
     */
    public int ownedTargetCount() {
        return targetClassNames.length;
    }

    /**
     * Executes {@code targetTransformed}.
     *
     * @return the result
     */
    public boolean targetTransformed() {
        return transformer.targetTransformed();
    }

    /**
     * Registration and transformation are not attachment; only this reports a control inserted.
     *
     * @return the result
     */
    public boolean controlAttached() {
        return NativeMeshMirrorBridge.controlAttached();
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) return;
            closed = true;
            rollback();
        }
    }

    /** Must be called under lifecycleLock; revokes runtime state even when restoration fails. */
    private void rollback() {
        transformer.deactivate();
        final List<String> failures = new ArrayList<>();
        bound = false;
        try {
            NativeMeshMirrorBridge.uninstall();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.add("MESH_MIRROR_BRIDGE_UNINSTALL_FAILED");
        }
        if (installed) {
            installed = false;
            final VerifiedInstall<String> toClose = handle;
            handle = null;
            if (toClose != null) {
                try {
                    toClose.close();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.add("MESH_MIRROR_TRANSFORMER_REMOVE_FAILED");
                }
            }
            restoreLoadedTargets(failures);
        }
        if (contributionObserver != null) {
            try {
                contributionObserver.close();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.add("MESH_MIRROR_CONTRIBUTION_OBSERVER_CLOSE_FAILED");
            } finally {
                contributionObserver = null;
            }
        }
        if (ui != null) {
            try {
                ui.resetSession();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.add("MESH_MIRROR_UI_RESET_FAILED");
            }
        }
        if (axis != null) {
            try {
                axis.resetSession();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.add("MESH_MIRROR_AXIS_RESET_FAILED");
            }
        }
        failures.forEach(this::report);
        report("MESH_MIRROR_DIAG stage=HOOK_CLOSED");
    }

    private void restoreLoadedTargets(final List<String> failures) {
        // PREMAIN cannot know the host loader yet, so a null hostClassLoader would widen
        // restoration to every loader. Prefer the loader the transformer actually admitted.
        final ClassLoader owner =
                transformer.admittedClassLoader() == null ? hostClassLoader : transformer.admittedClassLoader();
        if (owner == null) return;
        try {
            // One enumeration, but one request per owner: a refused owner must not hide the
            // restore of the owners that follow it.
            final List<Class<?>> targets = VerifiedHookInstallerSupport.captureFreshLoadedClasses(instrumentation)
                    .select(owner, type -> isTarget(safeName(type)) && instrumentation.isModifiableClass(type));
            for (final Class<?> type : targets) {
                try {
                    VerifiedHookInstallerSupport.retransformAll(instrumentation, List.of(type));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.add("MESH_MIRROR_RESTORE_FAILED owner=" + safeName(type));
                    failures.add("MESH_MIRROR_DIAG stage=RESTORE_FAILED owner=" + safeName(type));
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.add("MESH_MIRROR_RESTORE_ENUMERATION_FAILED");
            failures.add("MESH_MIRROR_DIAG stage=RESTORE_FAILED owner=ENUMERATION");
        }
    }

    private void rejectLoadedTargets() {
        final LoadedClassIndex loaded;
        try {
            loaded = loadedClasses();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            report("MESH_MIRROR_UNAVAILABLE_LOADED_CLASS_ENUMERATION_FAILED");
            throw new IllegalStateException("mesh mirror loaded-class enumeration failed", failure);
        }
        for (final String target : targetClassNames) {
            if (loaded.containsName(target)) {
                report("MESH_MIRROR_UNAVAILABLE_TARGET_ALREADY_LOADED owner=" + target);
                throw new IllegalStateException("mesh mirror target is already loaded: " + target);
            }
        }
    }

    /**
     * @return the phase snapshot this installer was handed, or a fresh one when it installs on its
     *     own outside a phase pass
     */
    private LoadedClassIndex loadedClasses() {
        return loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation);
    }

    private void report(final String message) {
        diagnostics.add(message);
        try {
            diagnostic.accept(message);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics must not reopen a closed host boundary.
        }
    }

    private static String safeName(final Class<?> type) {
        return type.getName();
    }

    private boolean isTarget(final String name) {
        for (String target : targetClassNames) if (name.equals(target)) return true;
        return false;
    }
}
