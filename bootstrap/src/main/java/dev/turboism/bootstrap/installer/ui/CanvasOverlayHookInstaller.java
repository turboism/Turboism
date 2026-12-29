package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.CanvasOverlayHookTransformer;
import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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
                        final byte[] candidate = super.transform(
                                module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                        if (candidate != null) {
                            if (modelingViewOwner.equals(className)) {
                                emittedModelingView.set(true);
                            } else if (actionManagerOwner.equals(className)) {
                                emittedActionManager.set(true);
                            }
                        }
                        return candidate;
                    }
                };

        final AtomicReference<Registration> stableSlotsRef = new AtomicReference<>();
        final BatchRetransform.Participant participant = new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                final List<Class<?>> loadedTargets = new ArrayList<>(2);
                final Class<?> modelingView = exactClass(hostClassLoader, modelingViewOwner);
                if (modelingView != null) {
                    loadedTargets.add(modelingView);
                }
                final Class<?> actionManager = exactClass(hostClassLoader, actionManagerOwner);
                if (actionManager != null) {
                    loadedTargets.add(actionManager);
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
                if (!instrumentation.removeTransformer(transformer)) {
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
        if (restoreModelingView) {
            toRestore.add(requireModifiableOwner(hostClassLoader, modelingViewOwner));
        }
        if (restoreActionManager) {
            toRestore.add(requireModifiableOwner(hostClassLoader, actionManagerOwner));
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

    private Class<?> requireModifiableOwner(final ClassLoader hostClassLoader, final String ownerInternalName) {
        final Class<?> owner = exactClass(hostClassLoader, ownerInternalName);
        if (owner == null) {
            throw new IllegalStateException(
                    "canvas overlay owner " + ownerInternalName + " was transformed but can no longer be discovered");
        }
        if (!instrumentation.isModifiableClass(owner)) {
            throw new IllegalStateException(
                    "canvas overlay owner " + ownerInternalName + " is not modifiable for restoration");
        }
        return owner;
    }

    private static Class<?> exactClass(final ClassLoader hostClassLoader, final String ownerInternalName) {
        try {
            final Class<?> target = HostClassCache.load(hostClassLoader, ownerInternalName.replace('/', '.'), false);
            if (target.getClassLoader() != hostClassLoader) {
                throw new IllegalStateException("canvas overlay classloader identity is stale");
            }
            return target;
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }
}
