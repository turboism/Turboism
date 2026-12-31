package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.jar.JarFile;

/**
 * Reference-byte and attestation access for one install attempt: the routine opens the artifact once
 * and every target takes its official bytes from there, so a hook can never weave a class whose loader
 * or code source does not match the artifact that admitted it.
 *
 * <p>Already-loaded classes are attested and verified reflectively, while unloaded host classes are
 * verified statically from raw JAR bytecode via {@link ArtifactJarSession} and routed to load-time
 * weaving without triggering eager class loading.</p>
 */
public final class WeaveSource {

    private final String feature;
    private final InstallContext context;
    private final JarFile jar;
    private final Supplier<LoadedClassIndex> loadedIndexSupplier;
    private final List<Class<?>> loaded = new ArrayList<>();
    private LoadedClassIndex loadedIndex;
    private HostMemberVerifier.BytecodeInspector bytecodeInspector;

    /**
     * Creates a new {@code WeaveSource} instance.
     *
     * @param feature the feature
     * @param context the context
     * @param jar the jar
     */
    public WeaveSource(final String feature, final InstallContext context, final JarFile jar) {
        this(feature, context, jar, context::loadedClassIndex);
    }

    WeaveSource(
            final String feature,
            final InstallContext context,
            final JarFile jar,
            final Supplier<LoadedClassIndex> loadedIndexSupplier) {
        this.feature = feature;
        this.context = context;
        this.jar = jar;
        this.loadedIndexSupplier = Objects.requireNonNull(loadedIndexSupplier, "loadedIndexSupplier");
    }

    /** @return the located host artifact this install is verified against */
    public Path artifact() {
        return context.artifact();
    }

    /** @return the host class loader the woven classes are defined by */
    public ClassLoader loader() {
        return context.hostLoader();
    }

    /**
     * @return the instrumentation this attempt registers through, for a hook whose reviewed-target
     *     expression must read the loaded bytes of a dependency class
     */
    public Instrumentation instrumentation() {
        return context.instrumentation();
    }

    /**
     * Loads one host class without initializing it and attests its loader and code source.
     *
     * @param internalName the class's internal name, such as {@code com/live2d/...}
     * @return the attested class
     * @throws Exception when the class cannot be loaded or does not belong to the artifact/loader
     */
    public Class<?> load(final String internalName) throws Exception {
        final Class<?> type = HostClassCache.load(
                context.hostLoader(), VerifiedHookInstallerSupport.toBinaryName(internalName), false);
        VerifiedHookInstallerSupport.attestClassSource(
                type, context.hostLoader(), context.artifact(), feature + " host loader or artifact mismatch");
        loaded.add(type);
        return type;
    }

    /**
     * Looks up an already-loaded host class in the phase {@link LoadedClassSnapshot} without
     * triggering class loading when the class is absent. If already loaded under the host loader,
     * its loader and code source are attested fail-closed.
     *
     * @param internalName the class's JVM internal name, such as {@code com/live2d/...}
     * @return the attested loaded class, or {@code null} when not yet loaded
     * @throws Exception when the loaded class does not belong to the admitted artifact/loader
     */
    public Class<?> loadedOrNull(final String internalName) throws Exception {
        final String binaryName = VerifiedHookInstallerSupport.toBinaryName(internalName);
        final Class<?> existing = findLoadedUnderHostLoader(binaryName);
        if (existing == null) {
            return null;
        }
        VerifiedHookInstallerSupport.attestClassSource(
                existing, context.hostLoader(), context.artifact(), feature + " host loader or artifact mismatch");
        loaded.add(existing);
        return existing;
    }

    /**
     * Verifies that {@code internalName} is present: if already loaded under the host loader, its
     * loader and artifact are attested; if unloaded, its {@code .class} entry must exist in the
     * admitted host JAR.
     *
     * @param internalName the class's JVM internal name
     * @throws Exception when attestation fails or the JAR entry is missing
     */
    public void verifyClass(final String internalName) throws Exception {
        if (loadedOrNull(internalName) != null) {
            return;
        }
        referenceBytes(internalName);
    }

    /**
     * Verifies that {@code ownerInternalName.name+descriptor} exists: uses existing reflective
     * {@link HostMemberVerifier#requireMethod(Class, String, String)} when the owner class is
     * already loaded, or static bytecode verification via {@link ArtifactJarSession} when unloaded.
     *
     * @param ownerInternalName JVM internal name of the owner class
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @throws Exception when attestation fails or the method is absent/mismatched
     */
    public void verifyMethod(final String ownerInternalName, final String name, final String descriptor)
            throws Exception {
        final Class<?> loadedOwner = findLoadedForVerification(ownerInternalName);
        if (loadedOwner != null) {
            HostMemberVerifier.requireMethod(loadedOwner, name, descriptor);
            return;
        }
        inspector().requireMethod(ownerInternalName, name, descriptor);
    }

    /**
     * Verifies that {@code ownerInternalName.name:descriptor} exists: uses existing reflective
     * {@link HostMemberVerifier#requireField(Class, String, String)} when the owner class is
     * already loaded, or static bytecode verification via {@link ArtifactJarSession} when unloaded.
     *
     * @param ownerInternalName JVM internal name of the owner class
     * @param name exact field name
     * @param descriptor exact JVM field type descriptor
     * @throws Exception when attestation fails or the field is absent/mismatched
     */
    public void verifyField(final String ownerInternalName, final String name, final String descriptor)
            throws Exception {
        final Class<?> loadedOwner = findLoadedForVerification(ownerInternalName);
        if (loadedOwner != null) {
            HostMemberVerifier.requireField(loadedOwner, name, descriptor);
            return;
        }
        inspector().requireField(ownerInternalName, name, descriptor);
    }

    /**
     * Verifies that {@code subclassInternalName} is a {@code final} direct subclass of
     * {@code expectedSuperInternalName} using reflection when already loaded or static bytecode
     * inspection when unloaded.
     *
     * @param subclassInternalName JVM internal name of the subclass
     * @param expectedSuperInternalName JVM internal name of the expected direct superclass
     * @param errorPrefix prefix for the exception message when the invariant fails
     * @throws Exception when attestation fails or the subclass invariant is violated
     */
    public void verifyFinalSubclass(
            final String subclassInternalName, final String expectedSuperInternalName, final String errorPrefix)
            throws Exception {
        final Class<?> loadedSub = findLoadedForVerification(subclassInternalName);
        if (loadedSub != null) {
            final Class<?> superClass = loadedSub.getSuperclass();
            if (superClass == null
                    || !WeaveTarget.internalName(superClass).equals(expectedSuperInternalName)
                    || !java.lang.reflect.Modifier.isFinal(loadedSub.getModifiers())) {
                throw new IllegalStateException(errorPrefix + loadedSub.getName());
            }
            return;
        }
        inspector().requireFinalSubclass(subclassInternalName, expectedSuperInternalName, errorPrefix);
    }

    /**
     * Builds a {@link WeaveTarget} for {@code internalName}: returns an eager retransform target
     * when the class is already present in {@link LoadedClassSnapshot}, or verifies the JAR entry
     * and returns a load-time lazy target ({@link WeaveTarget#onLoad}) when unloaded.
     *
     * @param internalName exact JVM internal name of the target class
     * @param transformer the transformer
     * @param expectedMatches expected matched-site count, or {@code -1}
     * @param matches matched-site count accessor
     * @param failure refusal detail accessor
     * @return eager target if already loaded, else load-time lazy target
     * @throws Exception when attestation fails or the JAR entry is missing
     */
    public WeaveTarget target(
            final String internalName,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure)
            throws Exception {
        final Class<?> alreadyLoaded = loadedOrNull(internalName);
        if (alreadyLoaded != null) {
            return WeaveTarget.single(alreadyLoaded, transformer, expectedMatches, matches, failure);
        }
        referenceBytes(internalName);
        return WeaveTarget.onLoad(internalName, transformer, expectedMatches, matches, failure);
    }

    /** @return all host classes loaded through {@link #load(String)} during this preparation */
    List<Class<?>> loadedClasses() {
        return List.copyOf(loaded);
    }

    /**
     * @param type an attested host class
     * @return its official bytes, read from the artifact that admitted the hook
     * @throws Exception when the artifact does not contain the class entry
     */
    public byte[] referenceBytes(final Class<?> type) throws Exception {
        return VerifiedHookInstallerSupport.readReferenceBytes(jar, type);
    }

    /**
     * Reads the official class bytes for {@code internalName} directly from the admitted host JAR
     * without loading the class into the JVM.
     *
     * @param internalName exact JVM internal class name, e.g. {@code com/live2d/...}
     * @return the official class bytes from the admitted artifact
     * @throws Exception when the artifact does not contain the class entry
     */
    public byte[] referenceBytes(final String internalName) throws Exception {
        Objects.requireNonNull(internalName, "internalName");
        final String entryName = internalName + ".class";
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
     * @return the phase {@link LoadedClassIndex} snapshot without triggering eager class loading
     */
    public LoadedClassIndex loadedClassIndex() {
        return loadedIndex();
    }

    /**
     * Verifies that {@code internalName + ".class"} exists in the opened host artifact when an
     * artifact JAR was supplied to this install attempt.
     *
     * @param internalName exact JVM internal class name
     * @param missingMessage failure message when the entry is absent from the JAR
     */
    public void verifyStaticEntryIfArtifactPresent(final String internalName, final String missingMessage) {
        Objects.requireNonNull(internalName, "internalName");
        if (jar != null && jar.getJarEntry(internalName + ".class") == null) {
            throw new IllegalStateException(missingMessage);
        }
    }

    private LoadedClassIndex loadedIndex() {
        if (loadedIndex == null) {
            loadedIndex = loadedIndexSupplier.get();
        }
        return loadedIndex;
    }

    private Class<?> findLoadedUnderHostLoader(final String binaryName) {
        final List<Class<?>> matches = loadedIndex().named(binaryName);
        for (final Class<?> candidate : matches) {
            if (candidate.getClassLoader() == context.hostLoader()) {
                return candidate;
            }
        }
        return null;
    }

    private Class<?> findLoadedForVerification(final String internalName) throws Exception {
        final Class<?> hostLoaded = loadedOrNull(internalName);
        if (hostLoaded != null) {
            return hostLoaded;
        }
        final String binaryName = VerifiedHookInstallerSupport.toBinaryName(internalName);
        for (final Class<?> candidate : loadedIndex().named(binaryName)) {
            final ClassLoader candidateLoader = candidate.getClassLoader();
            if (candidateLoader == null || candidateLoader == ClassLoader.getPlatformClassLoader()) {
                return candidate;
            }
        }
        return null;
    }

    private HostMemberVerifier.BytecodeInspector inspector() {
        if (bytecodeInspector == null) {
            bytecodeInspector = HostMemberVerifier.bytecodeInspector(jar, context.hostLoader());
        }
        return bytecodeInspector;
    }
}
