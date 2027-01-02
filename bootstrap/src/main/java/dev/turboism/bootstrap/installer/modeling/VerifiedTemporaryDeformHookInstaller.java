package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.adapter.cubism.temporarydeform.NativeTemporaryDeformBridge;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformComboBoxCallbackBridge;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostProfile;
import dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformNativeTransformer;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Installs and retracts the loader-neutral temporary deform bridge and bytecode transformer for one
 * exact reviewed Cubism host session.
 */
public final class VerifiedTemporaryDeformHookInstaller implements AutoCloseable {

    private static final String LOG_COMPONENT = "temporary-deform";

    private final Instrumentation instrumentation;
    private final AttachmentMode attachmentMode;
    private final ClassLoader hostClassLoader;
    private final TemporaryDeformCoordinator coordinator;
    private final TemporaryDeformNativeTransformer transformer;
    private final LoadedClassIndex loadedClasses;

    private Registration bridgeRegistration;
    private Registration comboBridgeRegistration;
    private boolean transformerAdded;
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
        this.transformer = new TemporaryDeformNativeTransformer(
                Objects.requireNonNull(profile, "profile"),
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
        if (attachmentMode != AttachmentMode.PREMAIN) {
            throw new IllegalStateException("temporary deform hook is premain-only");
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("temporary deform retransformation is unavailable");
        }
        try {
            BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                @Override
                public Instrumentation instrumentation() {
                    return instrumentation;
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    return prepareAndRegisterLocked();
                }

                @Override
                public void finishAfterRetransform() {
                    finishAfterRetransformLocked();
                }

                @Override
                public void weave() {
                    weaveInlineLocked();
                }

                @Override
                public void resetAfterBatchRollback() {
                    close();
                }
            });
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: cleans up transformer and bridge before rethrowing with fatal prioritized
            Throwable toThrow = failure;
            try {
                closeLocked();
            } catch (Throwable cleanup) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
            }
            throw FatalErrors.propagate(toThrow);
        } catch (Exception failure) {
            Throwable toThrow = new IllegalStateException("temporary deform target retransform failed", failure);
            try {
                closeLocked();
            } catch (Throwable cleanup) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    private synchronized List<Class<?>> prepareAndRegisterLocked() {
        final List<Class<?>> alreadyLoaded = findLoadedTargets(false);
        bridgeRegistration = NativeTemporaryDeformBridge.install(coordinator);
        comboBridgeRegistration = TemporaryDeformComboBoxCallbackBridge.install();
        transformer.resetTransformedCount();
        HookInstrumentation.addTargetedTransformer(instrumentation, transformer, true, transformer.targetClassNames());
        transformerAdded = true;
        stagedTargetCount = alreadyLoaded.size();
        return alreadyLoaded;
    }

    private synchronized void finishAfterRetransformLocked() {
        if (stagedTargetCount > 0 && transformer.transformedCount() != stagedTargetCount) {
            throw new IllegalStateException("temporary deform retransform count mismatch: expected "
                    + stagedTargetCount
                    + ", got "
                    + transformer.transformedCount());
        }
        installed = true;
    }

    private synchronized void weaveInlineLocked() {
        final List<Class<?>> alreadyLoaded = prepareAndRegisterLocked();
        if (!alreadyLoaded.isEmpty()) {
            try {
                VerifiedHookInstallerSupport.retransformAll(instrumentation, alreadyLoaded);
            } catch (Exception failure) {
                throw new IllegalStateException("temporary deform target retransform failed", failure);
            }
        }
        finishAfterRetransformLocked();
    }

    @Override
    public synchronized void close() {
        closeLocked();
    }

    private void closeLocked() {
        installed = false;
        RuntimeException cleanupFailure = null;
        if (transformerAdded) {
            try {
                instrumentation.removeTransformer(transformer);
                final List<Class<?>> loaded = findLoadedTargets(true);
                if (!loaded.isEmpty()) {
                    VerifiedHookInstallerSupport.retransformAll(instrumentation, loaded);
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                cleanupFailure = new IllegalStateException("temporary deform bytecode restore failed", failure);
            } finally {
                transformerAdded = false;
            }
        }
        if (comboBridgeRegistration != null) {
            try {
                comboBridgeRegistration.close();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                final RuntimeException wrapped =
                        new IllegalStateException("temporary deform combo callback bridge close failed", failure);
                if (cleanupFailure == null) {
                    cleanupFailure = wrapped;
                } else {
                    cleanupFailure.addSuppressed(wrapped);
                }
            } finally {
                comboBridgeRegistration = null;
            }
        }
        if (bridgeRegistration != null) {
            try {
                bridgeRegistration.close();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                final RuntimeException wrapped =
                        new IllegalStateException("temporary deform bridge close failed", failure);
                if (cleanupFailure == null) {
                    cleanupFailure = wrapped;
                } else {
                    cleanupFailure.addSuppressed(wrapped);
                }
            } finally {
                bridgeRegistration = null;
            }
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    private List<Class<?>> findLoadedTargets(final boolean captureFresh) {
        final Class<?>[] all = (captureFresh
                        ? VerifiedHookInstallerSupport.captureFreshLoadedClasses(instrumentation)
                        : (loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation)))
                .all();
        final var expectedBinaryNames = transformer.targetClassNames().stream()
                .map(name -> VerifiedHookInstallerSupport.toBinaryName(name))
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
