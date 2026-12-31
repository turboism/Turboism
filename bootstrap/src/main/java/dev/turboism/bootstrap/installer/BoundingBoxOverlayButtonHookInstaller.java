package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.bytecode.ui.BoundingBoxOverlayButtonUpdateTransformer;
import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeBoundingBoxOverlayButtonBridge;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Installs and retracts the exact verified bounding-box update transformer.
 *
 * <p>Close restoration fresh-discovers the exact owner by binary name and verified
 * host-loader identity after the transformer is removed, so an owner that loaded after
 * installation is retransformed back to its exact original bytes. A loaded but
 * unmodifiable exact owner, a retransform failure, a wrong-loader duplicate, or an
 * inability to prove restoration is a structured cleanup failure; callbacks are made
 * inert before any of that runs.</p>
 */
public final class BoundingBoxOverlayButtonHookInstaller {

    /** Alias of the verified bounding-box update selector. */
    public static final String UPDATE_ALIAS = "cubism.ui-bounding-box-overlay.bounding-box.update";

    /** Alias of the verified private static setup-helper selector. */
    public static final String SETUP_BUTTON_ALIAS = "cubism.ui-bounding-box-overlay.bounding-box.setup-button";

    /** Alias of the verified offset-scaling selector. */
    public static final String VECTOR_TIMES_ALIAS = "cubism.ui-bounding-box-overlay.vector.times";

    /** Alias of the verified offset-addition selector. */
    public static final String VECTOR_PLUS_ALIAS = "cubism.ui-bounding-box-overlay.vector.plus";

    private final Instrumentation instrumentation;

    /**
     * Creates a new {@code BoundingBoxOverlayButtonHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     */
    public BoundingBoxOverlayButtonHookInstaller(final Instrumentation instrumentation) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
    }

    /**
     * Installs the exact verified update transformer and returns reversible cleanup.
     *
     * <p>The caller supplies selectors an already verified resolver produced, so this installer
     * never re-verifies the host and never widens the contract it was handed.</p>
     *
     * @param hostClassLoader loader that owns the host classes
     * @param updateSelector verified bounding-box update selector
     * @param setupButtonSelector verified private static setup-helper selector
     * @param vectorTimesSelector verified offset-scaling selector
     * @param vectorPlusSelector verified offset-addition selector
     * @return registration that deactivates callbacks, removes the transformer, and restores the owner
     */
    public Registration install(
            final ClassLoader hostClassLoader,
            final StaticSelector updateSelector,
            final StaticSelector setupButtonSelector,
            final StaticSelector vectorTimesSelector,
            final StaticSelector vectorPlusSelector) {
        return install(
                hostClassLoader, null, updateSelector, setupButtonSelector, vectorTimesSelector, vectorPlusSelector);
    }

    /**
     * Installs the exact verified update transformer, statically verifying an unloaded target
     * against {@code hostArtifact} when supplied, and returns reversible cleanup.
     *
     * @param hostClassLoader loader that owns the host classes
     * @param hostArtifact optional Cubism JAR path for static verification of an unloaded target
     * @param updateSelector verified bounding-box update selector
     * @param setupButtonSelector verified private static setup-helper selector
     * @param vectorTimesSelector verified offset-scaling selector
     * @param vectorPlusSelector verified offset-addition selector
     * @return registration that deactivates callbacks, removes the transformer, and restores the owner
     */
    public Registration install(
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final StaticSelector updateSelector,
            final StaticSelector setupButtonSelector,
            final StaticSelector vectorTimesSelector,
            final StaticSelector vectorPlusSelector) {
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("class retransformation is unavailable");
        }
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(updateSelector, "updateSelector");
        Objects.requireNonNull(setupButtonSelector, "setupButtonSelector");
        Objects.requireNonNull(vectorTimesSelector, "vectorTimesSelector");
        Objects.requireNonNull(vectorPlusSelector, "vectorPlusSelector");
        final AtomicBoolean emittedForOwner = new AtomicBoolean();
        final AtomicBoolean lazyPending = new AtomicBoolean();
        final AtomicBoolean lazyFailed = new AtomicBoolean();
        final AtomicReference<Runnable> lazyFailureCallback = new AtomicReference<>();
        final AtomicReference<Registration> stableSlotsRef = new AtomicReference<>();
        final AtomicReference<ClassFileTransformer> transformerRef = new AtomicReference<>();
        final ClassFileTransformer transformer =
                new BoundingBoxOverlayButtonUpdateTransformer(
                        hostClassLoader, updateSelector, setupButtonSelector, vectorTimesSelector, vectorPlusSelector) {
                    @Override
                    public byte[] transform(
                            final Module module,
                            final ClassLoader loader,
                            final String className,
                            final Class<?> classBeingRedefined,
                            final ProtectionDomain protectionDomain,
                            final byte[] classfileBuffer) {
                        final boolean checkLazy = classBeingRedefined == null
                                && loader == hostClassLoader
                                && updateSelector.ownerInternalName().equals(className)
                                && lazyPending.get();
                        final byte[] candidate;
                        try {
                            candidate = super.transform(
                                    module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                        } catch (final Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            if (checkLazy) {
                                handleLazyFailure(
                                        transformerRef.get(),
                                        stableSlotsRef,
                                        lazyPending,
                                        lazyFailed,
                                        lazyFailureCallback);
                            }
                            throw failure;
                        }
                        if (candidate != null
                                && updateSelector.ownerInternalName().equals(className)) {
                            emittedForOwner.set(true);
                            lazyPending.set(false);
                        } else if (checkLazy) {
                            handleLazyFailure(
                                    transformerRef.get(), stableSlotsRef, lazyPending, lazyFailed, lazyFailureCallback);
                        }
                        return candidate;
                    }
                };
        transformerRef.set(transformer);
        final BatchRetransform.Participant participant = new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                final LoadedClassIndex loaded = LoadedClassIndex.snapshot(instrumentation);
                final Class<?> target = findLoadedOwner(loaded, hostClassLoader, updateSelector.ownerInternalName());
                if (target == null) {
                    verifyStaticTarget(hostArtifact, updateSelector.ownerInternalName());
                    lazyPending.set(true);
                } else {
                    lazyPending.set(false);
                }
                stableSlotsRef.set(NativeBoundingBoxOverlayButtonBridge.installStableSlots());
                HookInstrumentation.addTargetedTransformer(
                        instrumentation, transformer, true, Set.of(updateSelector.ownerInternalName()));
                return target != null ? List.of(target) : List.of();
            }

            @Override
            public void finishAfterRetransform() {}

            @Override
            public void weave() {
                final List<Class<?>> targets = prepareAndRegister();
                try {
                    if (!targets.isEmpty()) {
                        instrumentation.retransformClasses(targets.toArray(Class<?>[]::new));
                    }
                } catch (Exception failure) {
                    instrumentation.removeTransformer(transformer);
                    final Registration slots = stableSlotsRef.getAndSet(null);
                    if (slots != null) {
                        slots.close();
                    }
                    throw new IllegalStateException("bounding-box overlay hook installation failed", failure);
                }
            }

            @Override
            public void resetAfterBatchRollback() {
                instrumentation.removeTransformer(transformer);
                final Registration slots = stableSlotsRef.getAndSet(null);
                if (slots != null) {
                    slots.close();
                }
                emittedForOwner.set(false);
                lazyPending.set(false);
            }

            @Override
            public void setLazyFailureCallback(final Runnable callback) {
                lazyFailureCallback.set(callback);
            }
        };
        try {
            BatchRetransform.deferOrWeave(participant);
        } catch (RuntimeException runtime) {
            throw runtime;
        } catch (Exception failure) {
            throw new IllegalStateException("bounding-box overlay hook installation failed", failure);
        }
        return () -> {
            // Make callbacks inert before restoring the exact original owner bytes.
            NativeBoundingBoxOverlayButtonBridge.deactivateCallbacks();
            final Runnable closeSlots = () -> {
                final Registration slots = stableSlotsRef.getAndSet(null);
                if (slots != null) {
                    slots.close();
                }
            };
            try {
                final boolean removed = instrumentation.removeTransformer(transformer);
                if (!removed && !lazyFailed.get()) {
                    closeSlots.run();
                    throw new IllegalStateException("bounding-box overlay hook was not installed");
                }
                restoreOwner(hostClassLoader, updateSelector.ownerInternalName(), emittedForOwner, closeSlots);
            } catch (RuntimeException | Error failure) {
                closeSlots.run();
                throw failure;
            }
        };
    }

    /**
     * Retransforms the exact owner to its original bytes when transformed bytecode was
     * emitted for it. The owner is fresh-discovered by binary name through the verified
     * host loader after transformer removal, covering owners that loaded after
     * installation; a discovery, loader-identity, modifiability or retransform failure is
     * a structured cleanup failure.
     */
    private void restoreOwner(
            final ClassLoader hostClassLoader,
            final String ownerInternalName,
            final AtomicBoolean emittedForOwner,
            final Runnable closeSlots) {
        if (!emittedForOwner.get()) {
            closeSlots.run();
            return;
        }
        final Class<?> owner =
                findLoadedOwner(LoadedClassIndex.captureFresh(instrumentation), hostClassLoader, ownerInternalName);
        if (owner == null) {
            closeSlots.run();
            return;
        }
        if (!instrumentation.isModifiableClass(owner)) {
            throw new IllegalStateException("bounding-box overlay owner is not modifiable; transformed bytes cannot be "
                    + "restored to the exact original");
        }
        BatchRetransform.restoreOrDefer(
                instrumentation,
                List.of(owner),
                closeSlots,
                failure -> new IllegalStateException(
                        "bounding-box overlay hook cleanup failed to restore exact original bytes", failure));
        if (BatchRetransform.isRestoreBatchActive()) {
            BatchRetransform.afterRestore(closeSlots);
        }
    }

    private void handleLazyFailure(
            final ClassFileTransformer transformer,
            final AtomicReference<Registration> stableSlotsRef,
            final AtomicBoolean lazyPending,
            final AtomicBoolean lazyFailed,
            final AtomicReference<Runnable> lazyFailureCallback) {
        lazyPending.set(false);
        lazyFailed.set(true);
        NativeBoundingBoxOverlayButtonBridge.deactivateCallbacks();
        if (transformer != null) {
            try {
                instrumentation.removeTransformer(transformer);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        final Registration slots = stableSlotsRef.getAndSet(null);
        if (slots != null) {
            try {
                slots.close();
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        final Runnable callback = lazyFailureCallback.get();
        if (callback != null) {
            callback.run();
        }
    }

    private static void verifyStaticTarget(final Path hostArtifact, final String ownerInternalName) {
        if (hostArtifact == null) {
            return;
        }
        final String entryName = ownerInternalName + ".class";
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(hostArtifact)) {
            if (handle.jar().getJarEntry(entryName) == null) {
                throw new IllegalStateException(
                        "bounding-box overlay target class is absent from host artifact: " + ownerInternalName);
            }
        } catch (final IOException failure) {
            throw new IllegalStateException(
                    "bounding-box overlay static artifact verification failed for " + ownerInternalName, failure);
        }
    }

    private static Class<?> findLoadedOwner(
            final LoadedClassIndex loadedIndex, final ClassLoader hostClassLoader, final String ownerInternalName) {
        final String binaryName = ownerInternalName.replace('/', '.');
        final List<Class<?>> onHostLoader = loadedIndex.select(List.of(binaryName), hostClassLoader);
        if (!onHostLoader.isEmpty()) {
            return onHostLoader.get(0);
        }
        for (final Class<?> candidate : loadedIndex.all()) {
            if (candidate != null && binaryName.equals(candidate.getName())) {
                throw new IllegalStateException("bounding-box classloader identity is stale");
            }
        }
        return null;
    }
}
