package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Wraps a transformer that covers one or more unloaded lazy targets so first-load weaving runs
 * match-count and post-weave verification fail-closed without triggering eager class loading.
 */
final class VerifiedLazyWeaveTransformer<T> implements ClassFileTransformer {

    private final VerifiedInstall<T> owner;
    private final ClassFileTransformer delegate;
    private final Map<String, WeaveTarget> lazyTargetsByOwner;
    private final boolean singleTargetForTransformer;

    VerifiedLazyWeaveTransformer(
            final VerifiedInstall<T> owner,
            final ClassFileTransformer delegate,
            final Map<String, WeaveTarget> lazyTargetsByOwner,
            final boolean singleTargetForTransformer) {
        this.owner = owner;
        this.delegate = delegate;
        this.lazyTargetsByOwner = lazyTargetsByOwner;
        this.singleTargetForTransformer = singleTargetForTransformer;
    }

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer)
            throws IllegalClassFormatException {
        return transform(null, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer)
            throws IllegalClassFormatException {
        if (owner.lazyFailed || owner.closed) {
            return null;
        }
        final WeaveTarget lazyTarget = className == null ? null : lazyTargetsByOwner.get(className);
        if (lazyTarget == null) {
            return invokeDelegate(module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }
        synchronized (owner.lazyLock) {
            if (owner.lazyFailed || owner.closed) {
                return null;
            }
            if (!owner.pendingLazyOwners.contains(className)) {
                return invokeDelegate(
                        module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
            }
            final int beforeMatches = lazyTarget.matches().getAsInt();
            final boolean captureLazySlots = owner.bridgeHandle.shouldCaptureLazySlots();
            final Set<String> emittedSlotKeys = captureLazySlots ? new LinkedHashSet<>() : Set.of();
            final byte[] transformed;
            try (AutoCloseable ignoredCapture =
                    captureLazySlots ? SlotBridgeEmitter.captureSlotKeys(emittedSlotKeys) : null) {
                transformed = invokeDelegate(
                        module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                owner.failLazyWeave(
                        className, "transformer threw " + failure.getClass().getSimpleName(), failure);
                return null;
            }
            final String failureMessage = lazyTarget.failure().get();
            if (failureMessage != null) {
                owner.failLazyWeave(className, "rewrite was not admitted: " + failureMessage, null);
                return null;
            }
            final int afterMatches = lazyTarget.matches().getAsInt();
            final int expected = lazyTarget.expectedMatches();
            if (expected > 0) {
                if (transformed == null) {
                    owner.failLazyWeave(
                            className,
                            "rewrite returned null bytecode for " + lazyTarget.displayName() + ", expected " + expected
                                    + " match(es)",
                            null);
                    return null;
                }
                if (afterMatches <= beforeMatches) {
                    owner.failLazyWeave(
                            className,
                            "rewrite did not match in " + lazyTarget.displayName() + " (matches=" + afterMatches
                                    + ", expected=" + expected + ")",
                            null);
                    return null;
                }
                if (afterMatches > expected) {
                    owner.failLazyWeave(
                            className,
                            "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected "
                                    + expected,
                            null);
                    return null;
                }
                if (singleTargetForTransformer && afterMatches != expected) {
                    owner.failLazyWeave(
                            className,
                            "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected "
                                    + expected,
                            null);
                    return null;
                }
            } else if (expected == 0 && afterMatches != 0) {
                owner.failLazyWeave(
                        className,
                        "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected 0",
                        null);
                return null;
            }
            owner.pendingLazyOwners.remove(className);
            if (transformed != null) {
                owner.wovenLazyOwners.add(className);
            }
            if (owner.pendingLazyOwners.isEmpty() && owner.eagerRetransformFinished) {
                try {
                    VerifiedInstallSupport.verifyWeave(owner.spec, owner.registered);
                    owner.spec.effects().confirmed(owner);
                    owner.effectsConfirmed = true;
                } catch (Throwable verificationFailure) {
                    FatalErrors.rethrowIfFatal(verificationFailure);
                    owner.wovenLazyOwners.remove(className);
                    owner.failLazyWeave(className, verificationFailure.getMessage(), verificationFailure);
                    return null;
                }
            }
            if (captureLazySlots && !emittedSlotKeys.isEmpty()) {
                owner.bridgeHandle.registerLazySlots(emittedSlotKeys);
            }
            return transformed;
        }
    }

    private byte[] invokeDelegate(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer)
            throws IllegalClassFormatException {
        return delegate.transform(module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
    }
}
