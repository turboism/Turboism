package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.adapter.cubism.temporarydeform.NativeTemporaryDeformBridge;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformComboBoxCallbackBridge;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostProfile;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformNativeTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Installs and retracts the loader-neutral temporary deform bridge and bytecode transformer for one
 * exact reviewed Cubism host session.
 */
public final class VerifiedTemporaryDeformHookInstaller implements AutoCloseable {

    private static final String LOG_COMPONENT = "temporary-deform";
    private static final Admission ADMISSION = new Admission("cubism.temporary-deform", PolicyCheck.SKIP, JvmCheck.ANY);

    private final Instrumentation instrumentation;
    private final AttachmentMode attachmentMode;
    private final ClassLoader hostClassLoader;
    private final TemporaryDeformCoordinator coordinator;
    private final TemporaryDeformHostProfile profile;
    private final TemporaryDeformNativeTransformer transformer;
    private final LoadedClassIndex loadedClasses;

    private VerifiedInstall<TemporaryDeformHostProfile> handle;
    private boolean installed;
    private int stagedTargetCount;

    /**
     * Creates a new {@code VerifiedTemporaryDeformHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param attachmentMode the attachmentMode
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param expectedArtifact the expectedArtifact
     * @param coordinator the coordinator
     * @param loadedClasses the loadedClasses
     */
    public VerifiedTemporaryDeformHookInstaller(
            final Instrumentation instrumentation,
            final AttachmentMode attachmentMode,
            final ClassLoader hostClassLoader,
            final TemporaryDeformHostProfile profile,
            final Path expectedArtifact,
            final TemporaryDeformCoordinator coordinator,
            final LoadedClassIndex loadedClasses) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.attachmentMode = Objects.requireNonNull(attachmentMode, "attachmentMode");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.transformer = new TemporaryDeformNativeTransformer(
                this.profile,
                hostClassLoader,
                Objects.requireNonNull(expectedArtifact, "expectedArtifact"),
                message -> RuntimeDiagnostics.debug(LOG_COMPONENT, message));
        this.loadedClasses = loadedClasses;
    }

    /** Installs the bridge and transformer, then retransforms already-loaded exact targets. */
    public synchronized void install() {
        if (installed) {
            return;
        }
        final WeaveSpec<TemporaryDeformHostProfile> spec = new WeaveSpec<>(
                ADMISSION,
                "temporary deform",
                ctx -> Optional.of(profile),
                new WeavePlan<>(
                        (ignoredProfile, source) -> {
                            final List<Class<?>> alreadyLoaded = findLoadedTargets(source.loadedClassIndex());
                            transformer.resetTransformedCount();
                            stagedTargetCount = alreadyLoaded.size();
                            final List<WeaveTarget> targets = new ArrayList<>(alreadyLoaded.size() + 1);
                            for (final Class<?> type : alreadyLoaded) {
                                targets.add(WeaveTarget.single(type, transformer, -1, () -> 0, () -> null));
                            }
                            targets.add(WeaveTarget.registeredOnlyInternalNames(
                                    transformer, transformer.targetClassNames()));
                            return List.copyOf(targets);
                        },
                        targets -> {
                            if (stagedTargetCount > 0 && transformer.transformedCount() != stagedTargetCount) {
                                return "temporary deform retransform count mismatch: expected "
                                        + stagedTargetCount
                                        + ", got "
                                        + transformer.transformedCount();
                            }
                            return null;
                        }),
                (ignoredProfile, ctx) -> new BridgeLayer() {
                    private Registration mainBridge;
                    private Registration comboBridge;

                    @Override
                    public void install() {
                        mainBridge = NativeTemporaryDeformBridge.install(coordinator);
                        try {
                            comboBridge = TemporaryDeformComboBoxCallbackBridge.install();
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            try {
                                mainBridge.close();
                            } catch (Throwable cleanup) {
                                FatalErrors.rethrowIfFatal(cleanup);
                                failure.addSuppressed(cleanup);
                            }
                            mainBridge = null;
                            throw FatalErrors.propagate(failure);
                        }
                    }

                    @Override
                    public void close() {
                        RuntimeException cleanupFailure = null;
                        final Registration combo = comboBridge;
                        comboBridge = null;
                        if (combo != null) {
                            try {
                                combo.close();
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                cleanupFailure = new IllegalStateException(
                                        "temporary deform combo callback bridge close failed", failure);
                            }
                        }
                        final Registration main = mainBridge;
                        mainBridge = null;
                        if (main != null) {
                            try {
                                main.close();
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                final RuntimeException wrapped =
                                        new IllegalStateException("temporary deform bridge close failed", failure);
                                if (cleanupFailure == null) {
                                    cleanupFailure = wrapped;
                                } else {
                                    cleanupFailure.addSuppressed(wrapped);
                                }
                            }
                        }
                        if (cleanupFailure != null) {
                            throw cleanupFailure;
                        }
                    }
                },
                new WeaveEffects<>() {
                    @Override
                    public void confirmed(final VerifiedInstall<TemporaryDeformHostProfile> h) {
                        synchronized (VerifiedTemporaryDeformHookInstaller.this) {
                            installed = true;
                        }
                    }
                },
                WeaveSpec.Options.builder()
                        .requirePremain(true)
                        .premainOnlyMessage("temporary deform hook is premain-only")
                        .retransformUnavailableMessage("temporary deform retransformation is unavailable")
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .restoreFailureMessage("temporary deform bytecode restore failed")
                        .build());
        final InstallContext context =
                InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses, attachmentMode);
        try {
            final var attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<TemporaryDeformHostProfile> ok) {
                handle = ok.hook();
            }
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("temporary deform target retransform failed", failure);
        }
    }

    @Override
    public synchronized void close() {
        installed = false;
        if (handle == null) {
            return;
        }
        final VerifiedInstall<TemporaryDeformHostProfile> toClose = handle;
        handle = null;
        toClose.close();
    }

    private List<Class<?>> findLoadedTargets(final LoadedClassIndex index) {
        final Class<?>[] all = index.all();
        final var expectedBinaryNames = transformer.targetClassNames().stream()
                .map(VerifiedHookInstallerSupport::toBinaryName)
                .collect(java.util.stream.Collectors.toSet());
        final var seen = new HashSet<String>();
        final List<Class<?>> exact = new ArrayList<>();
        for (final Class<?> type : all) {
            if (type == null || !expectedBinaryNames.contains(type.getName())) {
                continue;
            }
            if (type.getClassLoader() != hostClassLoader) {
                throw new IllegalStateException("TEMPORARY_DEFORM_LOADER_MISMATCH: " + type.getName());
            }
            if (!instrumentation.isModifiableClass(type)) {
                throw new IllegalStateException("TEMPORARY_DEFORM_TARGET_UNMODIFIABLE: " + type.getName());
            }
            if (!seen.add(type.getName())) {
                throw new IllegalStateException("TEMPORARY_DEFORM_TARGET_DUPLICATE: " + type.getName());
            }
            exact.add(type);
        }
        return List.copyOf(exact);
    }
}
