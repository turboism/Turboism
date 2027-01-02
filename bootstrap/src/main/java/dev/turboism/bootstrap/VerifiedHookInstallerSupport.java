package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.jar.JarFile;

/** Shared admission, capture and restoration primitives for the verified hook installers. */
public final class VerifiedHookInstallerSupport {

    /** Constant {@code BUNDLED_JOGL_RELATIVE_PATH}. */
    public static final String BUNDLED_JOGL_RELATIVE_PATH = "jogl/jogl-all.jar";

    private VerifiedHookInstallerSupport() {}

    /**
     * Resolves the bundled JOGL archive relative to the located Cubism host artifact.
     *
     * @param hostArtifact the hostArtifact
     * @return the result
     */
    public static Path resolveBundledJoglArtifact(final Path hostArtifact) {
        return Objects.requireNonNull(hostArtifact, "hostArtifact")
                .toAbsolutePath()
                .getParent()
                .resolve(BUNDLED_JOGL_RELATIVE_PATH)
                .normalize();
    }

    /**
     * Converts a JVM internal class name to the binary name a class loader resolves.
     *
     * <p>Every reviewed selector, target and hook profile publishes an internal name, while
     * {@link Class#forName} takes a binary name, so this is the one conversion the bootstrap layer
     * applies. The premain path must not reach into the framework core just to rename a class, which
     * is why the conversion lives here rather than being borrowed from one of those surfaces.</p>
     *
     * @param internalName the internal name, e.g. {@code com/live2d/cubism/doc/model/CModelSource}
     * @return the binary name, e.g. {@code com.live2d.cubism.doc.model.CModelSource}
     * @throws NullPointerException if {@code internalName} is {@code null}
     */
    public static String toBinaryName(final String internalName) {
        return Objects.requireNonNull(internalName, "internalName").replace('/', '.');
    }

    /**
     * Resolves a reviewed class for phase-level pre-capture without initializing it, returning
     * {@code null} when the class is unavailable or cannot be linked yet so the owning installer
     * handles it fail-closed during binding.
     *
     * @param loader class loader to resolve through (or {@code null} for bootstrap classes)
     * @param internalName JVM internal class name from a reviewed contract or target definition
     * @return the resolved class, or {@code null} when not yet loadable
     */
    public static Class<?> loadClassForPrecapture(final ClassLoader loader, final String internalName) {
        if (internalName == null || internalName.isEmpty()) {
            return null;
        }
        try {
            return HostClassCache.load(loader, toBinaryName(internalName), false);
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Adds {@code type} to {@code targets} only when non-null and modifiable by {@code instrumentation}.
     * @param targets the targets
     * @param instrumentation the instrumentation
     * @param type the type
     */
    public static void addPrecaptureClass(
            final Collection<Class<?>> targets, final Instrumentation instrumentation, final Class<?> type) {
        if (type != null && (instrumentation == null || instrumentation.isModifiableClass(type))) {
            targets.add(type);
        }
    }

    /**
     * Attests that a loaded class is defined by the expected loader and code source.
     *
     * @throws IllegalArgumentException with {@code failureMessage} when either check fails
     * @param type the type
     * @param expectedLoader the expectedLoader
     * @param expectedArtifact the expectedArtifact
     * @param failureMessage the failureMessage
     * @throws Exception if the operation fails
     */
    public static void attestClassSource(
            final Class<?> type,
            final ClassLoader expectedLoader,
            final Path expectedArtifact,
            final String failureMessage)
            throws Exception {
        if (type.getClassLoader() != expectedLoader
                || type.getProtectionDomain() == null
                || type.getProtectionDomain().getCodeSource() == null
                || !Path.of(type.getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI())
                        .toAbsolutePath()
                        .normalize()
                        .equals(expectedArtifact.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException(failureMessage);
        }
    }

    /**
     * Attests that a class belongs to the running JDK rather than the host or a plugin loader.
     *
     * @param type the type
     * @param failureMessage the failureMessage
     */
    public static void attestJdkClass(final Class<?> type, final String failureMessage) {
        if ((type.getClassLoader() != null && type.getClassLoader() != ClassLoader.getPlatformClassLoader())
                || (type.getProtectionDomain() != null
                        && type.getProtectionDomain().getCodeSource() != null)) {
            throw new IllegalArgumentException(failureMessage);
        }
    }

    /**
     * Reads the official class bytes for {@code type} from its reviewed artifact.
     *
     * @param jar the jar
     * @param type the type
     * @return the result
     * @throws Exception if the operation fails
     */
    public static byte[] readReferenceBytes(final JarFile jar, final Class<?> type) throws Exception {
        final String entryName = type.getName().replace('.', '/') + ".class";
        final long startedAt = System.nanoTime();
        try {
            final byte[] bytes = ArtifactJarSession.readClassBytes(jar, entryName);
            if (bytes == null) {
                throw new NullPointerException("missing jar entry: " + entryName);
            }
            return bytes;
        } finally {
            HookInstallCostProbe.recordReferenceRead(System.nanoTime() - startedAt);
        }
    }

    /**
     * Reads the official class bytes and fails closed with {@code missingMessage} when the artifact
     * does not contain the reviewed class entry.
     * @param jar the jar
     * @param type the type
     * @param missingMessage the missingMessage
     * @return the result
     * @throws Exception if the operation fails
     */
    public static byte[] readReferenceBytes(final JarFile jar, final Class<?> type, final String missingMessage)
            throws Exception {
        final String entryName = type.getName().replace('.', '/') + ".class";
        final long startedAt = System.nanoTime();
        try {
            final byte[] bytes = ArtifactJarSession.readClassBytes(jar, entryName);
            if (bytes == null) {
                throw new IllegalArgumentException(missingMessage);
            }
            return bytes;
        } finally {
            HookInstallCostProbe.recordReferenceRead(System.nanoTime() - startedAt);
        }
    }

    /**
     * Captures the current bytes of a loaded class through a transient retransformation observer.
     *
     * @param unmodifiableMessage failure message when the class cannot be retransformed, or
     *     {@code null} to let the retransformation itself report that condition
     * @param absentMessage failure message when the observer did not receive the class
     * @param instrumentation the instrumentation
     * @param type the type
     * @return the result
     * @throws Exception if the operation fails
     */
    public static byte[] captureLoadedBytes(
            final Instrumentation instrumentation,
            final Class<?> type,
            final String unmodifiableMessage,
            final String absentMessage)
            throws Exception {
        return captureLoadedBytes(instrumentation, type, unmodifiableMessage, absentMessage, null);
    }

    /**
     * Captures the current bytes of a loaded class and optionally verifies that the transient
     * observer was removed.
     * @param instrumentation the instrumentation
     * @param type the type
     * @param unmodifiableMessage the unmodifiableMessage
     * @param absentMessage the absentMessage
     * @param removalFailureMessage the removalFailureMessage
     * @return the result
     * @throws Exception if the operation fails
     */
    public static byte[] captureLoadedBytes(
            final Instrumentation instrumentation,
            final Class<?> type,
            final String unmodifiableMessage,
            final String absentMessage,
            final String removalFailureMessage)
            throws Exception {
        if (unmodifiableMessage != null && !instrumentation.isModifiableClass(type)) {
            throw new IllegalStateException(unmodifiableMessage);
        }
        final LoadedBytesCache cache = HookInstrumentation.captureCacheOf(instrumentation);
        if (cache != null) {
            final byte[] cached = cache.get(type);
            if (cached != null) {
                return cached;
            }
        }
        final long captureStartedAt = System.nanoTime();
        final byte[] captured;
        try {
            captured = captureLoadedBytesUncounted(instrumentation, type, absentMessage, removalFailureMessage);
        } finally {
            HookInstallCostProbe.recordLoadedCapture(System.nanoTime() - captureStartedAt);
        }
        if (cache != null) {
            cache.put(type, captured);
        }
        return captured;
    }

    private static byte[] captureLoadedBytesUncounted(
            final Instrumentation instrumentation,
            final Class<?> type,
            final String absentMessage,
            final String removalFailureMessage)
            throws Exception {
        final AtomicReference<byte[]> result = new AtomicReference<>();
        final ClassFileTransformer observer = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final Module module,
                            final ClassLoader loader,
                            final String name,
                            final Class<?> redefined,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        if (redefined == type && bytes != null) result.set(bytes.clone());
                        return null;
                    }
                },
                Set.of(type.getName().replace('.', '/')));
        HookInstrumentation.captureLoadedBytesRaw(
                instrumentation, observer, new Class<?>[] {type}, removalFailureMessage);
        if (result.get() == null) {
            throw new IllegalStateException(absentMessage);
        }
        return result.get();
    }

    /**
     * Captures the loaded bytes of every class in {@code types} through one retransformation,
     * reusing phase-cached bytes for any unmodified class already captured in the same install
     * phase.
     *
     * <p>A hook that verifies several dependencies otherwise pays one retransformation per class.
     * The JVM accepts the whole uncached set in one call, and every hook still receives the same
     * bytes it would have read one class at a time.</p>
     *
     * @param instrumentation the instrumentation the hook installs through
     * @param types the classes whose current definitions must be observed
     * @param unmodifiableMessage failure message when any class cannot be retransformed
     * @param absentMessage failure message when a class was not observed
     * @param removalFailureMessage failure message when the observer cannot be removed
     * @return the observed bytes per class, in request order
     * @throws Exception if the operation fails
     */
    public static Map<Class<?>, byte[]> captureLoadedBytes(
            final Instrumentation instrumentation,
            final Collection<Class<?>> types,
            final String unmodifiableMessage,
            final String absentMessage,
            final String removalFailureMessage)
            throws Exception {
        final List<Class<?>> requested =
                types.stream().filter(Objects::nonNull).distinct().toList();
        if (requested.size() <= 1) {
            final Map<Class<?>, byte[]> single = new LinkedHashMap<>();
            for (final Class<?> type : requested) {
                single.put(
                        type,
                        captureLoadedBytes(
                                instrumentation, type, unmodifiableMessage, absentMessage, removalFailureMessage));
            }
            return single;
        }
        if (unmodifiableMessage != null) {
            for (final Class<?> type : requested) {
                if (!instrumentation.isModifiableClass(type)) {
                    throw new IllegalStateException(unmodifiableMessage);
                }
            }
        }
        final LoadedBytesCache cache = HookInstrumentation.captureCacheOf(instrumentation);
        final Map<Class<?>, byte[]> cachedHits = new LinkedHashMap<>();
        final List<Class<?>> misses = new ArrayList<>();
        for (final Class<?> type : requested) {
            final byte[] cached = cache == null ? null : cache.get(type);
            if (cached != null) {
                cachedHits.put(type, cached);
            } else {
                misses.add(type);
            }
        }
        if (misses.isEmpty()) {
            return cachedHits;
        }
        final long captureStartedAt = System.nanoTime();
        final Map<Class<?>, byte[]> observed = new ConcurrentHashMap<>();
        try {
            final Set<String> missInternalNames = new LinkedHashSet<>(misses.size());
            for (final Class<?> miss : misses) {
                missInternalNames.add(miss.getName().replace('.', '/'));
            }
            final ClassFileTransformer observer = TargetedClassFileTransformer.of(
                    new ClassFileTransformer() {
                        @Override
                        public byte[] transform(
                                final Module module,
                                final ClassLoader loader,
                                final String name,
                                final Class<?> redefined,
                                final ProtectionDomain domain,
                                final byte[] bytes) {
                            if (redefined != null && bytes != null) observed.putIfAbsent(redefined, bytes.clone());
                            return null;
                        }
                    },
                    missInternalNames);
            HookInstrumentation.captureLoadedBytesRaw(
                    instrumentation, observer, misses.toArray(Class<?>[]::new), removalFailureMessage);
        } finally {
            HookInstallCostProbe.recordLoadedCapture(System.nanoTime() - captureStartedAt);
        }
        final Map<Class<?>, byte[]> result = new LinkedHashMap<>(requested.size());
        for (final Class<?> type : requested) {
            final byte[] cached = cachedHits.get(type);
            if (cached != null) {
                result.put(type, cached);
                continue;
            }
            final byte[] bytes = observed.get(type);
            if (bytes == null) {
                throw new IllegalStateException(absentMessage);
            }
            if (cache != null) {
                cache.put(type, bytes);
            }
            result.put(type, bytes);
        }
        return result;
    }

    /**
     * Runs {@code close} after an installation failure and merges any secondary cleanup failure
     * onto {@code failure} with fatal JVM conditions prioritized.
     * @param failure the failure
     * @param close the close
     */
    public static void closeOnInstallFailure(final Throwable failure, final AutoCloseable close) {
        try {
            close.close();
        } catch (Exception | Error cleanup) {
            // @containment-exempt: cleanup failure merged, prioritizing fatal error
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(
                    dev.turboism.core.runtime.work.FatalErrors.mergeForCleanup(failure, cleanup));
        }
    }

    /**
     * Retransforms every already-loaded class with the exact binary name and host loader.
     *
     * @return the number of retransformed classes
     * @param instrumentation the instrumentation
     * @param targetClassName the targetClassName
     * @param hostClassLoader the hostClassLoader
     * @throws Exception if the operation fails
     */
    public static int retransformIfLoaded(
            final Instrumentation instrumentation, final String targetClassName, final ClassLoader hostClassLoader)
            throws Exception {
        return retransformIfLoaded(instrumentation, Set.of(targetClassName), hostClassLoader);
    }

    /**
     * Retransforms every already-loaded class whose binary name is in {@code targetClassNames} and
     * whose defining loader is {@code hostClassLoader}.
     *
     * <p>This overload enumerates the loaded classes itself. A hook that installs inside a phase
     * pass must prefer the {@link LoadedClassIndex} overload, so every hook of that pass shares one
     * enumeration.</p>
     *
     * @return the number of retransformed classes
     * @param instrumentation the instrumentation
     * @param targetClassNames the targetClassNames
     * @param hostClassLoader the hostClassLoader
     * @throws Exception if the operation fails
     */
    public static int retransformIfLoaded(
            final Instrumentation instrumentation,
            final Collection<String> targetClassNames,
            final ClassLoader hostClassLoader)
            throws Exception {
        return retransformIfLoaded(
                instrumentation, LoadedClassIndex.snapshot(instrumentation), targetClassNames, hostClassLoader);
    }

    /**
     * Retransforms every class of {@code index} whose binary name is in {@code targetClassNames} and
     * whose defining loader is {@code hostClassLoader}.
     *
     * <p>The index resolves the target names directly, so the lookup costs the number of target
     * names instead of the number of loaded classes.</p>
     *
     * @param index the loaded-class snapshot shared by this install pass
     * @return the number of retransformed classes
     * @param instrumentation the instrumentation
     * @param targetClassNames the targetClassNames
     * @param hostClassLoader the hostClassLoader
     * @throws Exception if the operation fails
     */
    public static int retransformIfLoaded(
            final Instrumentation instrumentation,
            final LoadedClassIndex index,
            final Collection<String> targetClassNames,
            final ClassLoader hostClassLoader)
            throws Exception {
        return retransformAll(
                instrumentation,
                index.select(targetClassNames, hostClassLoader).stream()
                        .filter(instrumentation::isModifiableClass)
                        .toList());
    }

    /**
     * Captures a fresh loaded-class index directly from {@code instrumentation} for teardown paths
     * that must discover classes loaded after installation.
     *
     * @param instrumentation the instrumentation
     * @return a fresh loaded-class index
     */
    public static LoadedClassIndex captureFreshLoadedClasses(final Instrumentation instrumentation) {
        return LoadedClassIndex.captureFresh(instrumentation);
    }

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
        retransformAll(instrumentation, loaded);
    }

    /** Collects eager and lazily woven owner classes to restore during {@link VerifiedInstall} close. */
    static Set<Class<?>> collectRestoreOwners(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final Collection<WeaveTarget> targets,
            final Set<String> wovenLazyOwners,
            final boolean restoreAllLoadedLazyTargets) {
        return collectRestoreOwners(
                instrumentation, hostLoader, null, targets, wovenLazyOwners, restoreAllLoadedLazyTargets, false, true);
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
                    if (instrumentation.isModifiableClass(candidate)) owners.add(candidate);
                }
            }
        } else if (!wovenLazyOwners.isEmpty()) {
            final List<String> binaryNames = wovenLazyOwners.stream()
                    .map(VerifiedHookInstallerSupport::toBinaryName)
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
                    if (foundNames.contains(binaryName)) continue;
                    try {
                        final Class<?> loaded = HostClassCache.load(hostLoader, binaryName, false);
                        if (loaded.getClassLoader() == hostLoader) owners.add(loaded);
                    } catch (ClassNotFoundException ignored) {
                        // Owner was never defined in this loader.
                    }
                }
            }
        }
        return owners;
    }

    /**
     * Retransforms {@code targets} in one request, so installation reaches one safepoint.
     *
     * @return the number of retransformed classes
     * @param instrumentation the instrumentation
     * @param targets the targets
     * @throws Exception if the operation fails
     */
    public static int retransformAll(final Instrumentation instrumentation, final Collection<Class<?>> targets)
            throws Exception {
        if (targets.isEmpty()) {
            return 0;
        }
        instrumentation.retransformClasses(targets.toArray(Class<?>[]::new));
        return targets.size();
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

    record PreparedTargets(List<WeaveTarget> targets, List<Class<?>> loadedClasses) {}

    /**
     * Wraps a mirror hook {@link ClassFileTransformer} to detect first-time lazy loads of required
     * targets on the admitted or expected host class loader and quietly close the owning installer
     * if transformation fails or returns {@code null} while still open.
     *
     * @param featurePrefix diagnostic prefix for wrapped non-runtime failures
     * @param delegate the underlying class file transformer
     * @param requiredInternalNames JVM internal names of required lazy targets
     * @param admittedClassLoader supplier for the class loader already admitted by the transformer
     * @param expectedHostLoader supplier for the expected host class loader
     * @param isClosed supplier reporting whether the owning installer is already closed
     * @param closeAction callback invoked quietly on lazy transformation failure
     * @return the wrapped {@link ClassFileTransformer}
     */
    public static ClassFileTransformer wrapLazyMirrorTransformer(
            final String featurePrefix,
            final ClassFileTransformer delegate,
            final Set<String> requiredInternalNames,
            final Supplier<ClassLoader> admittedClassLoader,
            final Supplier<ClassLoader> expectedHostLoader,
            final BooleanSupplier isClosed,
            final Runnable closeAction) {
        Objects.requireNonNull(featurePrefix, "featurePrefix");
        Objects.requireNonNull(delegate, "delegate");
        final Set<String> required = Set.copyOf(Objects.requireNonNull(requiredInternalNames, "requiredInternalNames"));
        Objects.requireNonNull(admittedClassLoader, "admittedClassLoader");
        Objects.requireNonNull(expectedHostLoader, "expectedHostLoader");
        Objects.requireNonNull(isClosed, "isClosed");
        Objects.requireNonNull(closeAction, "closeAction");
        return new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] classfileBuffer)
                    throws IllegalClassFormatException {
                final boolean isLazyTargetLoad = classBeingRedefined == null
                        && className != null
                        && required.contains(className)
                        && loader != null
                        && isAdmittedOrExpectedLoader(loader, admittedClassLoader.get(), expectedHostLoader.get());
                final byte[] result;
                try {
                    result = delegate.transform(
                            module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (isLazyTargetLoad) {
                        closeQuietlyOnLazyFailure(closeAction);
                    }
                    if (failure instanceof IllegalClassFormatException icfe) {
                        throw icfe;
                    }
                    if (failure instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException(featurePrefix + " lazy transform failed for " + className, failure);
                }
                if (isLazyTargetLoad && result == null && !isClosed.getAsBoolean()) {
                    closeQuietlyOnLazyFailure(closeAction);
                }
                return result;
            }
        };
    }

    /**
     * Checks whether {@code loader} matches the admitted class loader (when present) or the
     * expected host class loader.
     *
     * @param loader the class loader loading a candidate target class
     * @param admittedLoader the class loader already admitted by the transformer, or {@code null}
     * @param expectedHostLoader the expected host class loader, or {@code null}
     * @return {@code true} if {@code loader} is non-null and matches the admitted or expected loader
     */
    public static boolean isAdmittedOrExpectedLoader(
            final ClassLoader loader, final ClassLoader admittedLoader, final ClassLoader expectedHostLoader) {
        if (loader == null) {
            return false;
        }
        if (admittedLoader != null) {
            return loader == admittedLoader;
        }
        return expectedHostLoader == null || loader == expectedHostLoader;
    }

    /**
     * Invokes {@code closeAction} after a lazy transformation failure, suppressing non-fatal
     * failures while rethrowing fatal JVM errors.
     *
     * @param closeAction the cleanup callback to invoke
     */
    public static void closeQuietlyOnLazyFailure(final Runnable closeAction) {
        Objects.requireNonNull(closeAction, "closeAction");
        try {
            closeAction.run();
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    /**
     * Verifies already-loaded lazy targets were transformed on the resolved host loader and
     * statically verifies unloaded targets against {@code hostArtifact} or class loader resources.
     *
     * <p>Callers must hold their own lifecycle lock while invoking this method.</p>
     *
     * @param featurePrefix diagnostic prefix used for host-loader and artifact verification errors
     * @param instrumentation the instrumentation used to snapshot loaded classes
     * @param admittedLoader the class loader already admitted by the transformer, or {@code null}
     * @param locatedHostLoader the host class loader located at runtime, or {@code null}
     * @param hostArtifact optional host JAR path for static verification of unloaded targets
     * @param targetClassNames binary names of all required lazy target classes
     * @param transformedOwners JVM internal names of owners already transformed
     * @param expectedHostLoaderSink callback receiving the resolved host loader before verification
     * @param missingTransformMessage factory producing the error message when a loaded target was not transformed
     * @param missingStaticDefinitionMessage factory producing the error message when an unloaded target is missing
     * @return the resolved host class loader
     */
    public static ClassLoader verifyLazyTargets(
            final String featurePrefix,
            final Instrumentation instrumentation,
            final ClassLoader admittedLoader,
            final ClassLoader locatedHostLoader,
            final Path hostArtifact,
            final Collection<String> targetClassNames,
            final Set<String> transformedOwners,
            final Consumer<ClassLoader> expectedHostLoaderSink,
            final Function<String, String> missingTransformMessage,
            final Function<String, String> missingStaticDefinitionMessage) {
        Objects.requireNonNull(featurePrefix, "featurePrefix");
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(targetClassNames, "targetClassNames");
        Objects.requireNonNull(transformedOwners, "transformedOwners");
        Objects.requireNonNull(expectedHostLoaderSink, "expectedHostLoaderSink");
        Objects.requireNonNull(missingTransformMessage, "missingTransformMessage");
        Objects.requireNonNull(missingStaticDefinitionMessage, "missingStaticDefinitionMessage");
        if (admittedLoader != null && locatedHostLoader != null && admittedLoader != locatedHostLoader) {
            throw new IllegalStateException(featurePrefix + " runtime loader differs from the transformed host");
        }
        final ClassLoader loader = admittedLoader != null ? admittedLoader : locatedHostLoader;
        if (loader == null) {
            throw new IllegalStateException(featurePrefix + " host loader is not admitted");
        }
        expectedHostLoaderSink.accept(loader);
        final LoadedClassIndex loadedIndex = LoadedClassIndex.snapshot(instrumentation);
        for (final String target : targetClassNames) {
            final String internalName = target.replace('.', '/');
            final Class<?> loaded = findLoadedTarget(loadedIndex, loader, target);
            if (loaded != null) {
                if (loaded.getClassLoader() != loader) {
                    throw new IllegalStateException(featurePrefix + " lazy target loader mismatch: " + target);
                }
                if (!transformedOwners.contains(internalName)) {
                    throw new IllegalStateException(missingTransformMessage.apply(target));
                }
            } else if (!staticTargetExists(loader, hostArtifact, internalName, featurePrefix)) {
                throw new IllegalStateException(missingStaticDefinitionMessage.apply(target));
            }
        }
        return loader;
    }

    /**
     * Looks up a loaded class by binary name in {@code loadedIndex}, preferring a definition on
     * {@code expectedLoader} before falling back to any other loaded definition.
     *
     * @param loadedIndex the loaded-class snapshot to search
     * @param expectedLoader the preferred defining class loader
     * @param binaryName the binary class name to locate
     * @return the loaded class if present, or {@code null} otherwise
     */
    public static Class<?> findLoadedTarget(
            final LoadedClassIndex loadedIndex, final ClassLoader expectedLoader, final String binaryName) {
        Objects.requireNonNull(loadedIndex, "loadedIndex");
        Objects.requireNonNull(binaryName, "binaryName");
        final List<Class<?>> onExpected = loadedIndex.select(List.of(binaryName), expectedLoader);
        if (!onExpected.isEmpty()) {
            return onExpected.get(0);
        }
        for (final Class<?> candidate : loadedIndex.all()) {
            if (candidate != null && binaryName.equals(candidate.getName())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Checks whether the bytecode entry for {@code internalName} exists either inside
     * {@code hostArtifact} (when provided) or as a resource on {@code loader}.
     *
     * @param loader the host class loader used when {@code hostArtifact} is {@code null}
     * @param hostArtifact optional JAR path to inspect statically
     * @param internalName JVM internal name of the target class
     * @param featurePrefix diagnostic prefix for {@link IOException} failures
     * @return {@code true} if the class entry or resource exists
     */
    public static boolean staticTargetExists(
            final ClassLoader loader, final Path hostArtifact, final String internalName, final String featurePrefix) {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(internalName, "internalName");
        Objects.requireNonNull(featurePrefix, "featurePrefix");
        final String entryName = internalName + ".class";
        if (hostArtifact != null) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(hostArtifact)) {
                return handle.jar().getJarEntry(entryName) != null;
            } catch (final IOException failure) {
                throw new IllegalStateException(
                        featurePrefix + " static artifact verification failed for " + internalName, failure);
            }
        }
        return loader.getResource(entryName) != null;
    }
}
