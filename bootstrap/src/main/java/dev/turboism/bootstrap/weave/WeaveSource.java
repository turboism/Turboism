package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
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

    /** @return the instrumentation this attempt registers through, for a hook whose reviewed-target
     *     expression must read the loaded bytes of a dependency class
     */
    public Instrumentation instrumentation() {
        return context.instrumentation();
    }

    /** @return the loaded-class index for this install attempt */
    public LoadedClassIndex loadedClassIndex() {
        return loadedIndex();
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
        return loadedOrNull(internalName, context.artifact());
    }

    /**
     * Looks up an already-loaded host class in the phase {@link LoadedClassIndex} without
     * triggering class loading when the class is absent. If already loaded under the host loader,
     * its loader and code source are attested fail-closed against {@code expectedArtifact}.
     *
     * @param internalName the class's JVM internal name, such as {@code jogamp/opengl/...}
     * @param expectedArtifact the exact JAR artifact expected to own the class
     * @return the attested loaded class, or {@code null} when not yet loaded
     * @throws Exception when the loaded class does not belong to {@code expectedArtifact}
     */
    public Class<?> loadedOrNull(final String internalName, final Path expectedArtifact) throws Exception {
        final String binaryName = VerifiedHookInstallerSupport.toBinaryName(internalName);
        final Class<?> existing = findLoadedUnderHostLoader(binaryName);
        if (existing == null) {
            return null;
        }
        VerifiedHookInstallerSupport.attestClassSource(
                existing, context.hostLoader(), expectedArtifact, feature + " host loader or artifact mismatch");
        loaded.add(existing);
        return existing;
    }

    /**
     * Looks up an already-loaded JDK class (bootstrap or platform loader) in the phase
     * {@link LoadedClassIndex} without triggering class loading when absent. If already loaded,
     * its JDK code source is attested fail-closed.
     *
     * @param internalName the class's JVM internal name, such as {@code java/awt/Container}
     * @return the attested loaded JDK class, or {@code null} when not yet loaded
     */
    public Class<?> jdkLoadedOrNull(final String internalName) {
        final String binaryName = VerifiedHookInstallerSupport.toBinaryName(internalName);
        for (final Class<?> candidate : loadedIndex().named(binaryName)) {
            final ClassLoader candidateLoader = candidate.getClassLoader();
            if (candidateLoader == null || candidateLoader == ClassLoader.getPlatformClassLoader()) {
                VerifiedHookInstallerSupport.attestJdkClass(
                        candidate, feature + " JDK target loader mismatch: " + binaryName);
                loaded.add(candidate);
                return candidate;
            }
        }
        return null;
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
        requireJarEntry(internalName);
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
     * Verifies that {@code internalName} exists and carries the {@code final} modifier, using
     * reflection when already loaded or static bytecode inspection when unloaded.
     *
     * @param internalName JVM internal name of the class
     * @param errorPrefix prefix for the exception message when the invariant fails
     * @throws Exception when attestation fails or the class is missing or not final
     */
    public void verifyFinal(final String internalName, final String errorPrefix) throws Exception {
        final Class<?> loadedType = findLoadedForVerification(internalName);
        if (loadedType != null) {
            if (!java.lang.reflect.Modifier.isFinal(loadedType.getModifiers())) {
                throw new IllegalStateException(errorPrefix + loadedType.getName());
            }
            return;
        }
        inspector().requireFinal(internalName, errorPrefix);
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
        requireJarEntry(internalName);
        return WeaveTarget.onLoad(internalName, transformer, expectedMatches, matches, failure);
    }

    /**
     * Builds a {@link WeaveTarget} for {@code internalName} whose JAR entry existence was already
     * proven in the current preparation pass (for example by {@link #referenceBytes(String)}):
     * returns an eager retransform target when already loaded, or a load-time lazy target
     * ({@link WeaveTarget#onLoad}) without re-checking the JAR entry when unloaded.
     *
     * @param internalName exact JVM internal name of the target class
     * @param transformer the transformer
     * @param expectedMatches expected matched-site count, or {@code -1}
     * @param matches matched-site count accessor
     * @param failure refusal detail accessor
     * @return eager target if already loaded, else load-time lazy target
     * @throws Exception when attestation fails for an already-loaded class
     */
    public WeaveTarget targetVerifiedEntry(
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
        return WeaveTarget.onLoad(internalName, transformer, expectedMatches, matches, failure);
    }

    /**
     * Builds a {@link WeaveTarget} for {@code internalName} belonging to a bundled external JAR
     * artifact (such as JOGL or FlatLaf): returns an eager retransform target if already loaded
     * under the host loader, or verifies the JAR entry in {@code expectedArtifact} and returns a
     * load-time lazy target ({@link WeaveTarget#onLoad}) when unloaded.
     *
     * @param internalName exact JVM internal name of the target class
     * @param expectedArtifact the exact JAR artifact expected to own the class
     * @param transformer the transformer
     * @param expectedMatches expected matched-site count, or {@code -1}
     * @param matches matched-site count accessor
     * @param failure refusal detail accessor
     * @return eager target if already loaded, else load-time lazy target
     * @throws Exception when attestation fails or the JAR entry is missing
     */
    public WeaveTarget target(
            final String internalName,
            final Path expectedArtifact,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure)
            throws Exception {
        final Class<?> alreadyLoaded = loadedOrNull(internalName, expectedArtifact);
        if (alreadyLoaded != null) {
            return WeaveTarget.single(alreadyLoaded, transformer, expectedMatches, matches, failure);
        }
        requireJarEntry(internalName, expectedArtifact);
        return WeaveTarget.onLoad(internalName, transformer, expectedMatches, matches, failure);
    }

    /**
     * Builds a {@link WeaveTarget} for a JDK class ({@code internalName} defined by the bootstrap
     * or platform loader): returns an eager retransform target if already loaded, or verifies the
     * JRT class resource exists and returns a load-time lazy target ({@link WeaveTarget#onLoad})
     * when unloaded.
     *
     * @param internalName exact JVM internal name of the JDK target class
     * @param transformer the transformer
     * @param expectedMatches expected matched-site count, or {@code -1}
     * @param matches matched-site count accessor
     * @param failure refusal detail accessor
     * @return eager target if already loaded, else load-time lazy target
     * @throws Exception when attestation fails or the JDK class resource is missing
     */
    public WeaveTarget jdkTarget(
            final String internalName,
            final ClassFileTransformer transformer,
            final int expectedMatches,
            final IntSupplier matches,
            final Supplier<String> failure)
            throws Exception {
        final Class<?> alreadyLoaded = jdkLoadedOrNull(internalName);
        if (alreadyLoaded != null) {
            return WeaveTarget.single(alreadyLoaded, transformer, expectedMatches, matches, failure);
        }
        jdkReferenceBytes(internalName);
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
     * Reads the official class bytes for {@code internalName} directly from an external bundled
     * JAR artifact without loading the class into the JVM.
     *
     * @param internalName exact JVM internal class name
     * @param externalArtifact the external JAR artifact path
     * @return the official class bytes from {@code externalArtifact}
     * @throws Exception when the artifact cannot be read or does not contain the class entry
     */
    public byte[] referenceBytes(final String internalName, final Path externalArtifact) throws Exception {
        Objects.requireNonNull(internalName, "internalName");
        Objects.requireNonNull(externalArtifact, "externalArtifact");
        final String entryName = internalName + ".class";
        final long startedAt = System.nanoTime();
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(externalArtifact)) {
            final byte[] bytes = ArtifactJarSession.readClassBytes(handle.jar(), entryName);
            if (bytes == null) {
                throw new NullPointerException("missing jar entry: " + entryName);
            }
            return bytes;
        } finally {
            HookInstallCostProbe.recordReferenceRead(System.nanoTime() - startedAt);
        }
    }

    /**
     * Reads the class bytes for a JDK class ({@code internalName}) from the runtime image without
     * loading the class into the JVM.
     *
     * @param internalName exact JVM internal class name, e.g. {@code java/awt/Container}
     * @return the JDK class bytes
     * @throws Exception when the JDK class resource cannot be read
     */
    public byte[] jdkReferenceBytes(final String internalName) throws Exception {
        Objects.requireNonNull(internalName, "internalName");
        final String resourcePath = internalName + ".class";
        final long startedAt = System.nanoTime();
        try (var stream = ClassLoader.getPlatformClassLoader().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new NullPointerException("missing JDK class resource: /" + resourcePath);
            }
            return stream.readAllBytes();
        } finally {
            HookInstallCostProbe.recordReferenceRead(System.nanoTime() - startedAt);
        }
    }

    private void requireJarEntry(final String internalName) throws Exception {
        Objects.requireNonNull(internalName, "internalName");
        final String entryName = internalName + ".class";
        if (!ArtifactJarSession.hasClassEntry(jar, entryName)) {
            throw new NullPointerException("missing jar entry: " + entryName);
        }
    }

    private void requireJarEntry(final String internalName, final Path externalArtifact) throws Exception {
        Objects.requireNonNull(internalName, "internalName");
        Objects.requireNonNull(externalArtifact, "externalArtifact");
        final String entryName = internalName + ".class";
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(externalArtifact)) {
            if (!ArtifactJarSession.hasClassEntry(handle.jar(), entryName)) {
                throw new NullPointerException("missing jar entry: " + entryName);
            }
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
