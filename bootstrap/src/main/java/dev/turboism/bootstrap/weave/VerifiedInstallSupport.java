package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Package-private preparation, verification, batching, and restoration target helpers for
 * {@link VerifiedInstall} and its weave collaborators.
 */
final class VerifiedInstallSupport {

    private VerifiedInstallSupport() {}

    /**
     * Retransforms loaded, modifiable lazy targets from {@code targets} that are not yet present in
     * {@code alreadyWovenOwners}.
     */
    static void retransformLoadedLazyTargets(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final Collection<WeaveTarget> targets,
            final Set<String> alreadyWovenOwners)
            throws Exception {
        final List<String> binaryNames = new ArrayList<>();
        for (final WeaveTarget target : targets) {
            if (target.isLazyLoadTarget() && !alreadyWovenOwners.contains(target.targetInternalName())) {
                binaryNames.add(toBinaryName(target.targetInternalName()));
            }
        }
        if (binaryNames.isEmpty()) {
            return;
        }
        final List<Class<?>> loaded =
                LoadedClassIndex.captureFresh(instrumentation).select(binaryNames, hostLoader).stream()
                        .filter(instrumentation::isModifiableClass)
                        .toList();
        VerifiedHookInstallerSupport.retransformAll(instrumentation, loaded);
    }

    /**
     * Collects eager, observed, and lazily woven owner classes to restore during
     * {@link VerifiedInstall} close.
     */
    static Set<Class<?>> collectRestoreOwners(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final LoadedClassIndex optionalSnapshot,
            final Collection<WeaveTarget> targets,
            final Set<String> wovenLazyOwners,
            final boolean restoreAllLoadedLazyTargets,
            final boolean restoreObservedTargets,
            final boolean checkModifiableOnRestore) {
        final Set<Class<?>> owners = new LinkedHashSet<>();
        for (final WeaveTarget target : targets) {
            if (target.type() != null
                    && (checkModifiableOnRestore || instrumentation.isModifiableClass(target.type()))) {
                owners.add(target.type());
            }
        }
        if (restoreObservedTargets) {
            final Set<String> observedBinaryNames = new LinkedHashSet<>();
            for (final WeaveTarget target : targets) {
                for (final String internalName : target.observedInternalNames()) {
                    observedBinaryNames.add(toBinaryName(internalName));
                }
            }
            if (!observedBinaryNames.isEmpty()) {
                final LoadedClassIndex index =
                        optionalSnapshot != null ? optionalSnapshot : LoadedClassIndex.captureFresh(instrumentation);
                for (final Class<?> candidate : index.select(observedBinaryNames, hostLoader)) {
                    if (checkModifiableOnRestore || instrumentation.isModifiableClass(candidate)) {
                        owners.add(candidate);
                    }
                }
            }
        }
        if (restoreAllLoadedLazyTargets) {
            final List<String> lazyBinaryNames = targets.stream()
                    .filter(WeaveTarget::isLazyLoadTarget)
                    .map(target -> toBinaryName(target.targetInternalName()))
                    .distinct()
                    .toList();
            if (!lazyBinaryNames.isEmpty()) {
                for (final Class<?> candidate :
                        LoadedClassIndex.captureFresh(instrumentation).select(lazyBinaryNames, hostLoader)) {
                    if (instrumentation.isModifiableClass(candidate)) {
                        owners.add(candidate);
                    }
                }
            }
        } else if (!wovenLazyOwners.isEmpty()) {
            final List<String> binaryNames = wovenLazyOwners.stream()
                    .map(VerifiedInstallSupport::toBinaryName)
                    .toList();
            final LoadedClassIndex fresh = LoadedClassIndex.captureFresh(instrumentation);
            final List<Class<?>> selected = fresh.select(binaryNames, hostLoader);
            owners.addAll(selected);
            final Set<String> foundNames = new LinkedHashSet<>(selected.size());
            selected.forEach(found -> foundNames.add(found.getName()));
            for (final String binaryName : binaryNames) {
                for (final Class<?> candidate : fresh.named(binaryName)) {
                    final ClassLoader candidateLoader = candidate.getClassLoader();
                    if (candidateLoader == null || candidateLoader == ClassLoader.getPlatformClassLoader()) {
                        owners.add(candidate);
                        foundNames.add(binaryName);
                    }
                }
            }
            if (foundNames.size() < binaryNames.size()) {
                for (final String binaryName : binaryNames) {
                    if (foundNames.contains(binaryName)) {
                        continue;
                    }
                    try {
                        final Class<?> loaded = HostClassCache.load(hostLoader, binaryName, false);
                        if (loaded.getClassLoader() == hostLoader) {
                            owners.add(loaded);
                        }
                    } catch (ClassNotFoundException ignored) {
                        // Owner was never defined in this loader.
                    }
                }
            }
        }
        return owners;
    }

    static <T> void deferToBatchRetransform(final VerifiedInstall<T> install, final Instrumentation instrumentation)
            throws Exception {
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public boolean supportsParallelPrepare() {
                return install.supportsParallelPrepare();
            }

            @Override
            public void prepareReadOnly() throws Exception {
                install.prepareReadOnly();
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return install.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() throws Exception {
                install.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                install.weave();
            }

            @Override
            public void resetAfterBatchRollback() {
                install.resetAfterBatchRollback();
            }
        });
    }

    static <T> void checkInstallPreconditions(
            final WeaveSpec<T> spec, final InstallContext context, final Instrumentation instrumentation) {
        final WeaveSpec.Options options = spec.options();
        if (options.requirePremain() && context.attachmentMode() != AttachmentMode.PREMAIN) {
            throw new IllegalStateException(
                    options.premainOnlyMessage() != null
                            ? options.premainOnlyMessage()
                            : spec.feature() + " lifecycle hook is premain-only.");
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(
                    options.retransformUnavailableMessage() != null
                            ? options.retransformUnavailableMessage()
                            : spec.feature() + " host cannot be transformed");
        }
    }

    static void verifyEagerTargets(
            final String feature,
            final List<WeaveTarget> registered,
            final Set<ClassFileTransformer> transformersWithLazyTargets) {
        for (final WeaveTarget target : registered) {
            if (target.isLazyLoadTarget()) {
                continue;
            }
            final String failure = target.failure().get();
            if (failure != null) {
                throw new IllegalStateException(feature + " rewrite was not admitted: " + failure);
            }
            if (transformersWithLazyTargets.contains(target.transformer())) {
                continue;
            }
            final int matches = target.matches().getAsInt();
            if (target.expectedMatches() >= 0 && matches != target.expectedMatches()) {
                throw new IllegalStateException(feature + " rewrite was not admitted: matched " + matches
                        + " site(s) in " + target.displayName() + ", expected " + target.expectedMatches());
            }
        }
    }

    static <T> void verifyWeave(final WeaveSpec<T> spec, final List<WeaveTarget> registered) {
        for (final WeaveTarget target : registered) {
            final String failure = target.failure().get();
            if (failure != null) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: " + failure);
            }
            final int matches = target.matches().getAsInt();
            if (target.expectedMatches() >= 0 && matches != target.expectedMatches()) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: matched " + matches
                        + " site(s) in " + target.displayName() + ", expected " + target.expectedMatches());
            }
        }
        final String unproven = spec.plan().postCheck().unsatisfied(registered);
        if (unproven != null) {
            throw new IllegalStateException(spec.feature() + " post-check failed: " + unproven);
        }
    }

    static <T> PreparedTargets prepareTargets(
            final WeaveSpec<T> spec,
            final InstallContext context,
            final T contract,
            final Instrumentation instrumentation)
            throws Exception {
        if (context.artifact() == null) {
            return prepareTargetsFromSource(
                    spec, contract, instrumentation, new WeaveSource(spec.feature(), context, null));
        }
        try (ArtifactJarSession.JarHandle jarHandle = ArtifactJarSession.openJar(context.artifact())) {
            return prepareTargetsFromSource(
                    spec, contract, instrumentation, new WeaveSource(spec.feature(), context, jarHandle.jar()));
        }
    }

    private static <T> PreparedTargets prepareTargetsFromSource(
            final WeaveSpec<T> spec, final T contract, final Instrumentation instrumentation, final WeaveSource source)
            throws Exception {
        final List<WeaveTarget> prepared = new ArrayList<>();
        final long prepareStartedAt = System.nanoTime();
        try {
            for (final WeaveTarget target : spec.plan().targets().create(contract, source)) {
                if (target.type() != null && !instrumentation.isModifiableClass(target.type())) {
                    throw new IllegalStateException(spec.feature() + " target unmodifiable: "
                            + target.type().getName());
                }
                prepared.add(target);
            }
        } finally {
            HookInstallCostProbe.recordStep("prepareMs", System.nanoTime() - prepareStartedAt);
        }
        return new PreparedTargets(List.copyOf(prepared), source.loadedClasses());
    }

    private static String toBinaryName(final String internalName) {
        return internalName.replace('/', '.');
    }

    record PreparedTargets(List<WeaveTarget> targets, List<Class<?>> loadedClasses) {}
}
