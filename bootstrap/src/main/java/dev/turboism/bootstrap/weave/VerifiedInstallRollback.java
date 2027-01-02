package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Release, transformer removal, and bytecode restoration logic for {@link VerifiedInstall}.
 */
final class VerifiedInstallRollback {

    private VerifiedInstallRollback() {}

    static <T> Throwable release(final VerifiedInstall<T> install) {
        synchronized (install) {
            install.prePreparedTargets = null;
            if (install.closed) {
                return null;
            }
            install.bridgeHandle.beginClose();
            final Throwable removed = attempt(() -> removeEveryTransformer(install));
            final Throwable withdrawn = attempt(() -> install.spec.effects().withdrawn(install));
            final WeaveSpec.Options options = install.spec.options();
            final WeaveSpec.RestorePolicy restorePolicy = options.restorePolicy();
            if (restorePolicy == WeaveSpec.RestorePolicy.NONE) {
                install.restored = install.registeredTransformers.isEmpty();
                final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
                install.closed = removed == null;
                return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), bridgeFailure);
            }
            if (restorePolicy == WeaveSpec.RestorePolicy.BEST_EFFORT_AFTER_BRIDGE_UNINSTALL) {
                final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
                final Set<Class<?>> owners = collectRestoreOwners(install);
                BatchRetransform.restoreBestEffortOrDefer(install.context.instrumentation(), owners);
                install.restored = install.registeredTransformers.isEmpty();
                install.closed = removed == null;
                return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), bridgeFailure);
            }
            final Function<Throwable, RuntimeException> restoreFailureWrapper = options.restoreFailureMessage() != null
                    ? failure -> new IllegalStateException(options.restoreFailureMessage(), failure)
                    : null;
            if (BatchRetransform.isRestoreBatchActive() && removed == null && withdrawn == null) {
                final Set<Class<?>> owners = collectRestoreOwners(install);
                if (owners.isEmpty()) {
                    install.restored = install.registeredTransformers.isEmpty();
                    final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
                    install.closed = true;
                    return bridgeFailure;
                }
                BatchRetransform.restoreOrDefer(
                        install.context.instrumentation(),
                        owners,
                        () -> {
                            synchronized (install) {
                                install.restored = install.registeredTransformers.isEmpty();
                                final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
                                install.closed = true;
                                if (bridgeFailure != null) {
                                    throw FatalErrors.propagate(bridgeFailure);
                                }
                            }
                        },
                        restoreFailureWrapper);
                return null;
            }
            if (restorePolicy == WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE && removed != null) {
                install.restored = false;
                return FatalErrors.mergeForCleanup(removed, withdrawn);
            }
            Throwable restoredBytes = attempt(() -> restoreOriginalDefinitions(install));
            if (restoredBytes != null && restoreFailureWrapper != null && !(restoredBytes instanceof Error)) {
                restoredBytes = restoreFailureWrapper.apply(restoredBytes);
            }
            if (restorePolicy == WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE && restoredBytes != null) {
                install.restored = false;
                return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), restoredBytes);
            }
            final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
            install.closed =
                    restorePolicy == WeaveSpec.RestorePolicy.ALWAYS || (removed == null && restoredBytes == null);
            return FatalErrors.mergeForCleanup(
                    FatalErrors.mergeForCleanup(removed, withdrawn),
                    FatalErrors.mergeForCleanup(restoredBytes, bridgeFailure));
        }
    }

    static <T> void removeEveryTransformer(final VerifiedInstall<T> install) {
        final List<WeaveTarget> reverse = new ArrayList<>(install.registered);
        Collections.reverse(reverse);
        final Set<ClassFileTransformer> attempted = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable failure = null;
        synchronized (install.lazyLock) {
            for (final WeaveTarget target : reverse) {
                final ClassFileTransformer original = target.transformer();
                if (!attempted.add(original)) {
                    continue;
                }
                final ClassFileTransformer registeredTransformer = install.registeredTransformers.get(original);
                if (registeredTransformer == null) continue;
                final Throwable removal = attempt(() -> remove(install, registeredTransformer));
                if (removal == null) install.registeredTransformers.remove(original);
                failure = FatalErrors.mergeForCleanup(failure, removal);
            }
        }
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    private static <T> void remove(final VerifiedInstall<T> install, final ClassFileTransformer transformer) {
        if (!install.context.instrumentation().removeTransformer(transformer)
                && !install.spec.options().lenientRemoval()) {
            throw new IllegalStateException(install.spec.feature() + " transformer removal not proven: "
                    + transformer.getClass().getName());
        }
    }

    private static <T> Set<Class<?>> collectRestoreOwners(final VerifiedInstall<T> install) {
        final WeaveSpec.Options options = install.spec.options();
        final LoadedClassIndex snapshot = options.useSnapshotOnRestore() ? install.context.loadedClassIndex() : null;
        return VerifiedInstallSupport.collectRestoreOwners(
                install.context.instrumentation(),
                install.context.hostLoader(),
                snapshot,
                install.registered,
                install.wovenLazyOwners,
                install.restoreAllLoadedLazyTargets,
                options.restoreObservedTargetsOnClose(),
                options.checkModifiableOnRestore());
    }

    private static <T> void restoreOriginalDefinitions(final VerifiedInstall<T> install) throws Exception {
        final Set<Class<?>> owners = collectRestoreOwners(install);
        if (owners.isEmpty()) {
            install.restored = install.registeredTransformers.isEmpty();
            return;
        }
        final Class<?>[] targets = owners.toArray(Class<?>[]::new);
        if (install.spec.options().checkModifiableOnRestore()) {
            for (final Class<?> owner : targets) {
                if (!install.context.instrumentation().isModifiableClass(owner)) {
                    throw new IllegalStateException(
                            install.spec.feature() + " owner is not modifiable: " + owner.getName());
                }
            }
        }
        final Throwable batchFailure =
                attempt(() -> install.context.instrumentation().retransformClasses(targets));
        if (batchFailure == null) {
            install.restored = install.registeredTransformers.isEmpty();
            return;
        }
        if (targets.length == 1) {
            throw FatalErrors.propagate(batchFailure);
        }
        Throwable merged = null;
        for (final Class<?> owner : targets) {
            merged = FatalErrors.mergeForCleanup(
                    merged, attempt(() -> install.context.instrumentation().retransformClasses(owner)));
        }
        throw FatalErrors.propagate(merged != null ? merged : batchFailure);
    }

    private static Throwable attempt(final Step step) {
        try {
            step.run();
            return null;
        } catch (Exception | Error failure) {
            // @containment-exempt: the close sequence runs every step and rethrows via FatalErrors.propagate of the
            // merged failure
            return failure;
        }
    }

    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }
}
