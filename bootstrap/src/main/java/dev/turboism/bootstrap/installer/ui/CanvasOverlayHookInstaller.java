package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.CanvasOverlayHookTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Installs and retracts the exact verified canvas overlay bytecode hooks on
 * {@code CEViewContext_ModelingView} and {@code CEActionManager}.
 */
public final class CanvasOverlayHookInstaller {

    private static final Admission ADMISSION =
            new Admission("cubism.ui-canvas-overlay", PolicyCheck.SKIP, JvmCheck.ANY);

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
        final ClassFileTransformer transformer = new CanvasOverlayHookTransformer(
                hostClassLoader, updateSceneSelector, keyPressedSelector, mouseActionSelector);
        final AtomicReference<Registration> stableSlotsRef = new AtomicReference<>();

        final WeaveSpec<List<String>> spec = new WeaveSpec<>(
                ADMISSION,
                "canvas overlay",
                ctx -> Optional.of(List.of(modelingViewOwner, actionManagerOwner)),
                new WeavePlan<>(
                        (owners, source) -> {
                            final List<WeaveTarget> targets = new ArrayList<>(owners.size());
                            for (final String owner : owners) {
                                final Class<?> loaded = exactClass(hostClassLoader, owner);
                                if (loaded != null) {
                                    targets.add(WeaveTarget.single(loaded, transformer, -1, () -> 0, () -> null));
                                } else {
                                    targets.add(WeaveTarget.onLoad(owner, transformer, -1, () -> 0, () -> null));
                                }
                            }
                            return targets;
                        },
                        WeavePlan.PostCheck.NONE),
                (owners, ctx) -> new BridgeLayer() {
                    @Override
                    public void install() {
                        stableSlotsRef.set(NativeCanvasOverlayBridge.installStableSlots());
                    }

                    @Override
                    public void close() {
                        final Registration slots = stableSlotsRef.getAndSet(null);
                        if (slots != null) {
                            slots.close();
                        }
                    }
                },
                new WeaveEffects<>() {
                    @Override
                    public void withdrawn(final VerifiedInstall<List<String>> hook) {
                        NativeCanvasOverlayBridge.deactivateCallbacks();
                    }
                });

        final VerifiedInstall<List<String>> hook;
        try {
            final VerifiedInstall.Attempt<List<String>> attempt =
                    VerifiedInstall.install(spec, InstallContext.withoutArtifact(instrumentation, hostClassLoader));
            if (attempt instanceof VerifiedInstall.Attempt.Installed<List<String>> installed) {
                hook = installed.hook();
            } else {
                throw new IllegalStateException(VerifiedInstall.refusedMessage("canvas overlay"));
            }
        } catch (RuntimeException runtime) {
            throw runtime;
        } catch (Exception failure) {
            throw new IllegalStateException("canvas overlay hook installation failed", failure);
        }

        return () -> {
            NativeCanvasOverlayBridge.deactivateCallbacks();
            try {
                hook.close();
            } catch (RuntimeException failure) {
                final String message = failure.getMessage();
                if (message != null
                        && (message.contains("not modifiable")
                                || message.contains("could not be removed")
                                || message.contains("was not installed"))) {
                    throw failure;
                }
                throw new IllegalStateException(
                        "canvas overlay hook cleanup failed to restore exact original bytes", failure);
            }
        };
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
