package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.warpalt.NativeWarpAltMirrorBridge;
import dev.turboism.adapter.cubism.warpalt.WarpAltMirrorHostProfile;
import dev.turboism.adapter.cubism.warpalt.WarpAltMirrorNativeMethodTransformer;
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

/**
 * Owns the exact reviewed warp Alt-mirror transformer and its two-phase lifecycle:
 * the transformer is installed during premain so the host class is caught on first
 * definition, and the bridge is bound only after the lazy target is defined through
 * the admitted host loader and a participating plugin is admitted.
 */
public final class VerifiedWarpAltMirrorHookInstaller implements AutoCloseable {
    private static final Admission ADMISSION = new Admission("cubism.warp.alt-mirror", PolicyCheck.SKIP, JvmCheck.ANY);

    /** Active premain installer reference shared between the contributor and agent failure cleanup. */
    public static final AtomicReference<AutoCloseable> CURRENT = TurboismAgent.PremainMirrorHookSlots.WARP_ALT_MIRROR;

    /**
     * Closes {@code candidate} if it is still the active premain installer.
     *
     * @param candidate the candidate
     */
    public static void closeCurrent(final VerifiedWarpAltMirrorHookInstaller candidate) {
        if (candidate == null || !CURRENT.compareAndSet(candidate, null)) {
            return;
        }
        candidate.close();
    }

    private final Instrumentation instrumentation;
    private final WarpAltMirrorNativeMethodTransformer transformer;
    private final ClassFileTransformer registeredTransformer;
    private final WarpAltMirrorHostProfile profile;
    private final String pointMoveClassName;
    private final String dragTickClassName;
    private final String weightWriteClassName;
    private final String greenTickClassName;
    private final String actionDispatchClassName;
    private final String inputIngressClassName;
    private final String artMeshMoveClassName;
    private final Consumer<String> diagnostic;
    private final LoadedClassIndex loadedClasses;
    private final Object lifecycleLock = new Object();
    private volatile ClassLoader expectedHostLoader;
    private VerifiedInstall<String> handle;
    private boolean installed;
    private boolean bound;
    private boolean closed;
    private Runnable capabilityRevocation = () -> {};

    /**
     * Creates a new {@code VerifiedWarpAltMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param profile the profile
     */
    public VerifiedWarpAltMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final WarpAltMirrorHostProfile profile) {
        this(instrumentation, hostClassLoader, hostArtifact, profile, ignored -> {});
    }

    /**
     * Creates a new {@code VerifiedWarpAltMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param profile the profile
     * @param diagnostic the diagnostic
     */
    public VerifiedWarpAltMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final WarpAltMirrorHostProfile profile,
            final Consumer<String> diagnostic) {
        this(instrumentation, hostClassLoader, hostArtifact, profile, java.util.Set.of(), diagnostic);
    }

    /**
     * Creates a new {@code VerifiedWarpAltMirrorHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param profile the profile
     * @param targetOwners the targetOwners
     * @param diagnostic the diagnostic
     */
    public VerifiedWarpAltMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final WarpAltMirrorHostProfile profile,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic) {
        this(instrumentation, hostClassLoader, hostArtifact, profile, targetOwners, diagnostic, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact the hostArtifact
     * @param profile the profile
     * @param targetOwners the targetOwners
     * @param diagnostic the diagnostic
     */
    public VerifiedWarpAltMirrorHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final WarpAltMirrorHostProfile profile,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic,
            final LoadedClassIndex loadedClasses) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.loadedClasses = loadedClasses;
        this.transformer = new WarpAltMirrorNativeMethodTransformer(
                profile,
                hostClassLoader,
                hostArtifact == null ? null : hostArtifact.toAbsolutePath().normalize(),
                targetOwners,
                this::report);
        this.artMeshMoveClassName = VerifiedHookInstallerSupport.toBinaryName(profile.artMeshMoveOwner());
        this.pointMoveClassName = VerifiedHookInstallerSupport.toBinaryName(profile.pointMoveOwner());
        this.dragTickClassName = VerifiedHookInstallerSupport.toBinaryName(profile.dragTickOwner());
        this.weightWriteClassName = VerifiedHookInstallerSupport.toBinaryName(profile.weightWriteOwner());
        this.greenTickClassName = VerifiedHookInstallerSupport.toBinaryName(profile.greenTickOwner());
        this.actionDispatchClassName = VerifiedHookInstallerSupport.toBinaryName(profile.actionDispatchOwner());
        this.inputIngressClassName = VerifiedHookInstallerSupport.toBinaryName(profile.inputIngressOwner());
        this.expectedHostLoader = hostClassLoader;
        final Set<String> requiredInternalNames = Set.of(
                profile.artMeshMoveOwner(),
                profile.pointMoveOwner(),
                profile.dragTickOwner(),
                profile.greenTickOwner(),
                profile.weightWriteOwner(),
                profile.actionDispatchOwner(),
                profile.inputIngressOwner());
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
                    throw new IllegalStateException("warp alt mirror lazy transform failed for " + className, failure);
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

    /** Installs the transformer during premain; it intentionally stays unbound. */
    public void install() {
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("warp alt mirror hook installer is closed");
            if (installed) return;
            try {
                if (!instrumentation.isRetransformClassesSupported()) {
                    throw new IllegalStateException("warp alt mirror retransform is not supported");
                }
                rejectLoadedTargets();
                final Set<String> targetInternalNames = java.util.Set.copyOf(List.of(
                        profile.artMeshMoveOwner(),
                        profile.pointMoveOwner(),
                        profile.dragTickOwner(),
                        profile.stripOwner(),
                        profile.greenTickOwner(),
                        profile.weightWriteOwner(),
                        profile.actionDispatchOwner(),
                        profile.inputIngressOwner()));
                final WeaveSpec<String> spec = new WeaveSpec<>(
                        ADMISSION,
                        "warp alt mirror",
                        ctx -> Optional.of("warp-alt-mirror"),
                        new WeavePlan<>(
                                (ignored, source) -> List.of(WeaveTarget.registeredOnlyInternalNames(
                                        registeredTransformer, targetInternalNames)),
                                WeavePlan.PostCheck.NONE),
                        BridgeFactory.none(),
                        WeaveEffects.none(),
                        WeaveSpec.Options.builder()
                                .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                                .lenientRemoval(false)
                                .retransformUnavailableMessage("warp alt mirror retransform is not supported")
                                .build());
                final ClassLoader contextLoader = expectedHostLoader != null
                        ? expectedHostLoader
                        : VerifiedWarpAltMirrorHookInstaller.class.getClassLoader();
                final InstallContext context =
                        InstallContext.withoutArtifact(instrumentation, contextLoader, loadedClasses);
                final var attempt = VerifiedInstall.install(spec, context);
                if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                    handle = ok.hook();
                }
                installed = true;
                report("WARP_ALT_MIRROR_DIAG stage=TRANSFORMER_REGISTERED");
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                closed = true;
                transformer.deactivate();
                final VerifiedInstall<String> toClose = handle;
                handle = null;
                if (toClose != null) {
                    try {
                        toClose.close();
                    } catch (Throwable cleanupFailure) {
                        FatalErrors.rethrowIfFatal(cleanupFailure);
                        if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                    }
                }
                throw new IllegalStateException("warp alt mirror hook installation failed", failure);
            }
        }
    }

    /**
     * Verifies already-loaded targets were transformed and statically verifies unloaded targets
     * without forcing class loading. Unloaded targets remain deferred for load-time weaving by the
     * registered premain transformer.
     *
     * @param hostClassLoader the hostClassLoader
     */
    public void defineLazyTargets(final ClassLoader hostClassLoader) {
        defineLazyTargets(hostClassLoader, null);
    }

    /**
     * Verifies already-loaded targets were transformed and statically verifies unloaded targets
     * against {@code hostArtifact} (when supplied) without forcing class loading.
     *
     * @param hostClassLoader the hostClassLoader
     * @param hostArtifact optional Cubism JAR path for static verification of unloaded targets
     */
    public void defineLazyTargets(final ClassLoader hostClassLoader, final Path hostArtifact) {
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("warp alt mirror hook installer is closed");
            if (!installed) throw new IllegalStateException("warp alt mirror transformer is not installed");
            final ClassLoader admitted = transformer.admittedClassLoader();
            if (admitted != null && hostClassLoader != null && admitted != hostClassLoader) {
                throw new IllegalStateException("warp alt mirror runtime loader differs from the transformed host");
            }
            final ClassLoader loader = admitted != null ? admitted : hostClassLoader;
            if (loader == null) {
                throw new IllegalStateException("warp alt mirror host loader is not admitted");
            }
            this.expectedHostLoader = loader;
            final LoadedClassIndex loadedIndex = LoadedClassIndex.snapshot(instrumentation);
            final Set<String> transformedOwners = transformer.transformedOwners();
            for (final String name : List.of(
                    artMeshMoveClassName,
                    pointMoveClassName,
                    dragTickClassName,
                    weightWriteClassName,
                    greenTickClassName,
                    actionDispatchClassName,
                    inputIngressClassName)) {
                final String internalName = name.replace('.', '/');
                final Class<?> loaded = findLoadedTarget(loadedIndex, loader, name);
                if (loaded != null) {
                    if (loaded.getClassLoader() != loader) {
                        throw new IllegalStateException("warp alt mirror lazy target loader mismatch: " + name);
                    }
                    if (!transformedOwners.contains(internalName)) {
                        throw new IllegalStateException(
                                "warp alt mirror required targets were not transformed: outcome="
                                        + transformer.outcome());
                    }
                } else if (!staticTargetExists(loader, hostArtifact, internalName)) {
                    throw new IllegalStateException("warp alt mirror lazy target definition failed for " + name);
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
                        "warp alt mirror static artifact verification failed for " + internalName, failure);
            }
        }
        return loader.getResource(entryName) != null;
    }

    /** Binds the runtime bridge to this already-installed transformer exactly once. */
    public void bind() {
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("warp alt mirror hook installer is closed");
            if (!installed) throw new IllegalStateException("warp alt mirror transformer is not installed");
            if (bound) return;
            NativeWarpAltMirrorBridge.diagnostics(this::report);
            NativeWarpAltMirrorBridge.install(true, profile);
            bound = true;
            report("WARP_ALT_MIRROR_DIAG stage=BRIDGE_BOUND");
        }
    }

    /** @return whether the transformer is installed. */
    public boolean installed() {
        synchronized (lifecycleLock) {
            return installed;
        }
    }

    /** @return whether the exact target method was transformed successfully. */
    public boolean targetTransformed() {
        return transformer.targetTransformed();
    }

    /**
     * Connects runtime capability withdrawal to every close path, including direct close.
     *
     * @param revoke the revoke
     */
    public void onClose(final Runnable revoke) {
        Objects.requireNonNull(revoke, "revoke");
        synchronized (lifecycleLock) {
            if (closed) {
                revoke.run();
            } else {
                capabilityRevocation = revoke;
            }
        }
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) return;
            closed = true;
            transformer.deactivate();
            final List<Throwable> failures = new ArrayList<>();
            try {
                capabilityRevocation.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.add(failure);
            }
            capabilityRevocation = () -> {};
            if (bound) {
                bound = false;
                try {
                    NativeWarpAltMirrorBridge.uninstall();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.add(failure);
                }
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
                        failures.add(new IllegalStateException("warp transformer removal was not confirmed", failure));
                    }
                }
                restoreLoadedTargets(failures);
            }
            report("WARP_ALT_MIRROR_DIAG stage=HOOK_CLOSED");
            if (!failures.isEmpty()) {
                final IllegalStateException failure = new IllegalStateException("warp hook cleanup incomplete");
                failures.forEach(failure::addSuppressed);
                throw failure;
            }
        }
    }

    private void restoreLoadedTargets(final List<Throwable> failures) {
        final ClassLoader owner = transformer.admittedClassLoader();
        final var transformed = transformer.transformedOwners();
        if (owner == null || transformed.isEmpty()) return;
        try {
            // One enumeration, but one request per owner: a refused owner must not hide the
            // restore of the owners that follow it.
            final List<Class<?>> targets = VerifiedHookInstallerSupport.captureFreshLoadedClasses(instrumentation)
                    .select(owner, type -> transformed.contains(type.getName().replace('.', '/')));
            for (final Class<?> type : targets) {
                try {
                    if (!instrumentation.isModifiableClass(type)) {
                        throw new IllegalStateException("warp target is not modifiable: " + type.getName());
                    }
                    VerifiedHookInstallerSupport.retransformAll(instrumentation, List.of(type));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.add(failure);
                    report("WARP_ALT_MIRROR_RESTORE_FAILED owner=" + type.getName());
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.add(failure);
            report("WARP_ALT_MIRROR_RESTORE_ENUMERATION_FAILED");
        }
    }

    /** Premain guarantee: the exact targets must not already be defined when we register. */
    private void rejectLoadedTargets() {
        final var loaded = loadedClasses();
        for (final String name : List.of(
                artMeshMoveClassName,
                pointMoveClassName,
                dragTickClassName,
                weightWriteClassName,
                greenTickClassName,
                actionDispatchClassName,
                inputIngressClassName)) {
            if (loaded.containsName(name)) {
                throw new IllegalStateException("warp alt mirror target is already loaded: " + name);
            }
        }
    }

    private void report(final String message) {
        try {
            diagnostic.accept(message);
        } catch (RuntimeException | Error ignored) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
            // A broken diagnostic sink must never break hook lifecycle.
        }
    }

    /**
     * @return the phase snapshot this installer was handed, or a fresh one when it installs on its
     *     own outside a phase pass
     */
    private LoadedClassIndex loadedClasses() {
        return loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation);
    }
}
