package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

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
                        null);
                return null;
            }
            final Throwable restoredBytes = attempt(() -> restoreOriginalDefinitions(install));
            final Throwable bridgeFailure = attempt(install.bridgeHandle::closeIfMaterialized);
            install.closed = removed == null && restoredBytes == null;
            return FatalErrors.mergeForCleanup(
                    FatalErrors.mergeForCleanup(removed, withdrawn),
                    FatalErrors.mergeForCleanup(restoredBytes, bridgeFailure));
        }
    }

    static <T> void removeEveryTransformer(final VerifiedInstall<T> install) {
        final List<WeaveTarget> reverse = new ArrayList<>(install.registered);
        Collections.reverse(reverse);
        Throwable failure = null;
        synchronized (install.lazyLock) {
            for (final WeaveTarget target : reverse) {
                final ClassFileTransformer original = target.transformer();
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
        if (!install.context.instrumentation().removeTransformer(transformer)) {
            throw new IllegalStateException(install.spec.feature() + " transformer removal not proven: "
                    + transformer.getClass().getName());
        }
    }

    private static <T> Set<Class<?>> collectRestoreOwners(final VerifiedInstall<T> install) {
        return VerifiedHookInstallerSupport.collectRestoreOwners(
                install.context.instrumentation(),
                install.context.hostLoader(),
                install.registered,
                install.wovenLazyOwners,
                install.restoreAllLoadedLazyTargets);
    }

    private static <T> void restoreOriginalDefinitions(final VerifiedInstall<T> install) throws Exception {
        final Set<Class<?>> owners = collectRestoreOwners(install);
        if (owners.isEmpty()) {
            install.restored = install.registeredTransformers.isEmpty();
            return;
        }
        final Class<?>[] targets = owners.toArray(Class<?>[]::new);
        for (final Class<?> owner : targets) {
            if (!install.context.instrumentation().isModifiableClass(owner)) {
                throw new IllegalStateException(
                        install.spec.feature() + " owner is not modifiable: " + owner.getName());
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
