package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.bytecode.ui.BoundingBoxOverlayButtonUpdateTransformer;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeBoundingBoxOverlayButtonBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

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
final class BoundingBoxOverlayButtonHookInstaller {

    /** Alias of the verified bounding-box update selector. */
    static final String UPDATE_ALIAS = "cubism.ui-bounding-box-overlay.bounding-box.update";

    /** Alias of the verified private static setup-helper selector. */
    static final String SETUP_BUTTON_ALIAS = "cubism.ui-bounding-box-overlay.bounding-box.setup-button";

    /** Alias of the verified offset-scaling selector. */
    static final String VECTOR_TIMES_ALIAS = "cubism.ui-bounding-box-overlay.vector.times";

    /** Alias of the verified offset-addition selector. */
    static final String VECTOR_PLUS_ALIAS = "cubism.ui-bounding-box-overlay.vector.plus";

    private final Instrumentation instrumentation;

    BoundingBoxOverlayButtonHookInstaller(final Instrumentation instrumentation) {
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
    Registration install(
            final ClassLoader hostClassLoader,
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
                        final byte[] candidate = super.transform(
                                module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                        if (candidate != null
                                && updateSelector.ownerInternalName().equals(className)) {
                            emittedForOwner.set(true);
                        }
                        return candidate;
                    }
                };
        final Class<?> target = exactClass(hostClassLoader, updateSelector.ownerInternalName());
        final Registration stableSlots = NativeBoundingBoxOverlayButtonBridge.installStableSlots();
        HookInstrumentation.addTargetedTransformer(
                instrumentation, transformer, true, Set.of(updateSelector.ownerInternalName()));
        try {
            if (target != null) {
                instrumentation.retransformClasses(target);
            }
        } catch (Exception failure) {
            instrumentation.removeTransformer(transformer);
            stableSlots.close();
            throw new IllegalStateException("bounding-box overlay hook installation failed", failure);
        }
        return () -> {
            // Make callbacks inert before restoring the exact original owner bytes.
            NativeBoundingBoxOverlayButtonBridge.deactivateCallbacks();
            try {
                if (!instrumentation.removeTransformer(transformer)) {
                    throw new IllegalStateException("bounding-box overlay hook was not installed");
                }
                restoreOwner(hostClassLoader, updateSelector.ownerInternalName(), emittedForOwner);
            } finally {
                stableSlots.close();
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
            final ClassLoader hostClassLoader, final String ownerInternalName, final AtomicBoolean emittedForOwner) {
        if (!emittedForOwner.get()) {
            return;
        }
        final Class<?> owner = exactClass(hostClassLoader, ownerInternalName);
        if (owner == null) {
            throw new IllegalStateException(
                    "bounding-box overlay owner was transformed but can no longer be discovered; "
                            + "exact original bytes cannot be proven restored");
        }
        if (!instrumentation.isModifiableClass(owner)) {
            throw new IllegalStateException("bounding-box overlay owner is not modifiable; transformed bytes cannot be "
                    + "restored to the exact original");
        }
        try {
            instrumentation.retransformClasses(owner);
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "bounding-box overlay hook cleanup failed to restore exact original bytes", failure);
        }
    }

    private static Class<?> exactClass(final ClassLoader hostClassLoader, final String ownerInternalName) {
        try {
            final Class<?> target = Class.forName(ownerInternalName.replace('/', '.'), false, hostClassLoader);
            if (target.getClassLoader() != hostClassLoader) {
                throw new IllegalStateException("bounding-box classloader identity is stale");
            }
            return target;
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }
}
