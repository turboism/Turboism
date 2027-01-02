package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.bytecode.ui.BoundingBoxOverlayButtonUpdateTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeBoundingBoxOverlayButtonBridge;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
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

    private static final Admission ADMISSION =
            new Admission("cubism.ui-bounding-box-overlay", PolicyCheck.SKIP, JvmCheck.ANY);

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

        final String ownerInternalName = updateSelector.ownerInternalName();
        final AtomicInteger matches = new AtomicInteger();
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
                        if (candidate != null && ownerInternalName.equals(className)) {
                            matches.incrementAndGet();
                        }
                        return candidate;
                    }
                };
        final AtomicReference<Registration> stableSlotsRef = new AtomicReference<>();

        final WeaveSpec<String> spec = new WeaveSpec<>(
                ADMISSION,
                "bounding-box overlay",
                ctx -> Optional.of(ownerInternalName),
                new WeavePlan<>(
                        (owner, source) -> {
                            final Class<?> target =
                                    findLoadedOwner(LoadedClassIndex.snapshot(instrumentation), hostClassLoader, owner);
                            if (target != null) {
                                return List.of(WeaveTarget.single(target, transformer, -1, () -> 0, () -> null));
                            }
                            if (hostArtifact != null) {
                                source.referenceBytes(owner);
                            }
                            return List.of(WeaveTarget.onLoad(owner, transformer, 1, matches::get, () -> null));
                        },
                        WeavePlan.PostCheck.NONE),
                (owner, ctx) -> new BridgeLayer() {
                    @Override
                    public void install() {
                        stableSlotsRef.set(NativeBoundingBoxOverlayButtonBridge.installStableSlots());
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
                    public void withdrawn(final VerifiedInstall<String> hook) {
                        NativeBoundingBoxOverlayButtonBridge.deactivateCallbacks();
                    }
                });

        final InstallContext context = hostArtifact != null
                ? InstallContext.of(instrumentation, hostArtifact, hostClassLoader)
                : InstallContext.withoutArtifact(instrumentation, hostClassLoader);
        final VerifiedInstall<String> hook;
        try {
            final VerifiedInstall.Attempt<String> attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<String> installed) {
                hook = installed.hook();
            } else {
                throw new IllegalStateException(VerifiedInstall.refusedMessage("bounding-box overlay"));
            }
        } catch (RuntimeException runtime) {
            throw runtime;
        } catch (Exception failure) {
            throw new IllegalStateException("bounding-box overlay hook installation failed", failure);
        }

        return () -> {
            // Make callbacks inert before restoring the exact original owner bytes.
            NativeBoundingBoxOverlayButtonBridge.deactivateCallbacks();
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
                        "bounding-box overlay hook cleanup failed to restore exact original bytes", failure);
            }
        };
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
