package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.CanvasOverlayHookTransformer;
import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Installs and retracts the exact verified canvas overlay bytecode hooks on
 * {@code CEViewContext_ModelingView} and {@code CEActionManager}.
 */
public final class CanvasOverlayHookInstaller {

    /** Alias of the verified {@code CEViewContext_ModelingView.updateScene} selector. */
    public static final String UPDATE_SCENE_ALIAS = "cubism.ui-canvas-overlay.modeling-view.update-scene";

    /** Alias of the verified {@code CEViewContext_ModelingView.keyPressed} selector. */
    public static final String KEY_PRESSED_ALIAS = "cubism.ui-canvas-overlay.modeling-view.key-pressed";

    /** Alias of the verified {@code CEActionManager.mouseAction} selector. */
    public static final String MOUSE_ACTION_ALIAS = "cubism.ui-canvas-overlay.action-manager.mouse-action";

    private final Instrumentation instrumentation;

    /**
     * Creates a new {@code CanvasOverlayHookInstaller}.
     *
     * @param instrumentation JVM instrumentation handle
     */
    public CanvasOverlayHookInstaller(final Instrumentation instrumentation) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
    }

    /**
     * Installs the verified canvas overlay transformer and returns a reversible cleanup handle.
     *
     * @param hostClassLoader verified host classloader
     * @param updateSceneSelector verified modeling view {@code updateScene} selector
     * @param keyPressedSelector verified modeling view {@code keyPressed} selector
     * @param mouseActionSelector verified action manager {@code mouseAction} selector
     * @return registration that deactivates callbacks, removes the transformer, and restores owners
     */
    public Registration install(
            final ClassLoader hostClassLoader,
            final StaticSelector updateSceneSelector,
            final StaticSelector keyPressedSelector,
            final StaticSelector mouseActionSelector) {
        return install(hostClassLoader, null, updateSceneSelector, keyPressedSelector, mouseActionSelector);
    }

    /**
     * Installs the verified canvas overlay transformer, statically verifying unloaded owners
     * against {@code hostArtifact} when supplied, and returns a reversible cleanup handle.
     *
     * @param hostClassLoader verified host classloader
     * @param hostArtifact optional Cubism JAR path for static verification of unloaded owners
     * @param updateSceneSelector verified modeling view {@code updateScene} selector
     * @param keyPressedSelector verified modeling view {@code keyPressed} selector
     * @param mouseActionSelector verified action manager {@code mouseAction} selector
     * @return registration that deactivates callbacks, removes the transformer, and restores owners
     */
    public Registration install(
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final StaticSelector updateSceneSelector,
            final StaticSelector keyPressedSelector,
            final StaticSelector mouseActionSelector) {
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("class retransformation is unavailable");
        }
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(updateSceneSelector, "updateSceneSelector");
        Objects.requireNonNull(keyPressedSelector, "keyPressedSelector");
        Objects.requireNonNull(mouseActionSelector, "mouseActionSelector");

        final String modelingViewOwner = updateSceneSelector.ownerInternalName();
        final String actionManagerOwner = mouseActionSelector.ownerInternalName();
        final AtomicBoolean emittedModelingView = new AtomicBoolean();
        final AtomicBoolean emittedActionManager = new AtomicBoolean();
        final Set<String> lazyPendingOwners = ConcurrentHashMap.newKeySet();
        final AtomicBoolean lazyFailed = new AtomicBoolean();
        final AtomicReference<Runnable> lazyFailureCallback = new AtomicReference<>();
        final AtomicReference<Registration> stableSlotsRef = new AtomicReference<>();
        final AtomicReference<ClassFileTransformer> transformerRef = new AtomicReference<>();

        final ClassFileTransformer transformer =
                new CanvasOverlayHookTransformer(
                        hostClassLoader, updateSceneSelector, keyPressedSelector, mouseActionSelector) {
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
                                && className != null
                                && lazyPendingOwners.contains(className);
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
                                        lazyPendingOwners,
                                        lazyFailed,
                                        lazyFailureCallback);
                            }
                            throw failure;
                        }
                        if (candidate != null) {
                            if (modelingViewOwner.equals(className)) {
                                emittedModelingView.set(true);
                                lazyPendingOwners.remove(modelingViewOwner);
                            } else if (actionManagerOwner.equals(className)) {
                                emittedActionManager.set(true);
                                lazyPendingOwners.remove(actionManagerOwner);
                            }
                        } else if (checkLazy) {
                            handleLazyFailure(
                                    transformerRef.get(),
                                    stableSlotsRef,
                                    lazyPendingOwners,
                                    lazyFailed,
                                    lazyFailureCallback);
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
                final List<Class<?>> loadedTargets = new ArrayList<>(2);
                lazyPendingOwners.clear();
                final Class<?> modelingView = findLoadedOwner(loaded, hostClassLoader, modelingViewOwner);
                if (modelingView != null) {
                    loadedTargets.add(modelingView);
                } else {
                    verifyStaticTarget(hostArtifact, modelingViewOwner);
                    lazyPendingOwners.add(modelingViewOwner);
                }
                final Class<?> actionManager = findLoadedOwner(loaded, hostClassLoader, actionManagerOwner);
                if (actionManager != null) {
                    loadedTargets.add(actionManager);
                } else {
                    verifyStaticTarget(hostArtifact, actionManagerOwner);
                    lazyPendingOwners.add(actionManagerOwner);
                }
                stableSlotsRef.set(NativeCanvasOverlayBridge.installStableSlots());
                HookInstrumentation.addTargetedTransformer(
                        instrumentation, transformer, true, Set.of(modelingViewOwner, actionManagerOwner));
                return loadedTargets;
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
                    throw new IllegalStateException("canvas overlay hook installation failed", failure);
                }
            }

            @Override
            public void resetAfterBatchRollback() {
                instrumentation.removeTransformer(transformer);
                final Registration slots = stableSlotsRef.getAndSet(null);
                if (slots != null) {
                    slots.close();
                }
                emittedModelingView.set(false);
                emittedActionManager.set(false);
                lazyPendingOwners.clear();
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
            throw new IllegalStateException("canvas overlay hook installation failed", failure);
        }

        return () -> {
            NativeCanvasOverlayBridge.deactivateCallbacks();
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
                    throw new IllegalStateException("canvas overlay hook was not installed");
                }
                restoreOwners(
                        hostClassLoader,
                        modelingViewOwner,
                        emittedModelingView.get(),
                        actionManagerOwner,
                        emittedActionManager.get(),
                        closeSlots);
            } catch (RuntimeException | Error failure) {
                closeSlots.run();
                throw failure;
            }
        };
    }

    private void restoreOwners(
            final ClassLoader hostClassLoader,
            final String modelingViewOwner,
            final boolean restoreModelingView,
            final String actionManagerOwner,
            final boolean restoreActionManager,
            final Runnable closeSlots) {
        final List<Class<?>> toRestore = new ArrayList<>(2);
        if (restoreModelingView || restoreActionManager) {
            final LoadedClassIndex freshIndex = LoadedClassIndex.captureFresh(instrumentation);
            if (restoreModelingView) {
                final Class<?> owner = findModifiableOwnerIfLoaded(freshIndex, hostClassLoader, modelingViewOwner);
                if (owner != null) {
                    toRestore.add(owner);
                }
            }
            if (restoreActionManager) {
                final Class<?> owner = findModifiableOwnerIfLoaded(freshIndex, hostClassLoader, actionManagerOwner);
                if (owner != null) {
                    toRestore.add(owner);
                }
            }
        }
        if (toRestore.isEmpty()) {
            closeSlots.run();
            return;
        }
        BatchRetransform.restoreOrDefer(
                instrumentation,
                toRestore,
                closeSlots,
                failure -> new IllegalStateException(
                        "canvas overlay hook cleanup failed to restore exact original bytes", failure));
        if (BatchRetransform.isRestoreBatchActive()) {
            BatchRetransform.afterRestore(closeSlots);
        }
    }

    private void handleLazyFailure(
            final ClassFileTransformer transformer,
            final AtomicReference<Registration> stableSlotsRef,
            final Set<String> lazyPendingOwners,
            final AtomicBoolean lazyFailed,
            final AtomicReference<Runnable> lazyFailureCallback) {
        lazyPendingOwners.clear();
        lazyFailed.set(true);
        NativeCanvasOverlayBridge.deactivateCallbacks();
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
                        "canvas overlay target class is absent from host artifact: " + ownerInternalName);
            }
        } catch (final IOException failure) {
            throw new IllegalStateException(
                    "canvas overlay static artifact verification failed for " + ownerInternalName, failure);
        }
    }

    private Class<?> findModifiableOwnerIfLoaded(
            final LoadedClassIndex loadedIndex, final ClassLoader hostClassLoader, final String ownerInternalName) {
        final Class<?> owner = findLoadedOwner(loadedIndex, hostClassLoader, ownerInternalName);
        if (owner == null) {
            return null;
        }
        if (!instrumentation.isModifiableClass(owner)) {
            throw new IllegalStateException(
                    "canvas overlay owner " + ownerInternalName + " is not modifiable for restoration");
        }
        return owner;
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
                throw new IllegalStateException("canvas overlay classloader identity is stale");
            }
        }
        return null;
    }
}
