package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The launch facts one verified hook may see, resolved once per launch by the caller: the
 * instrumentation it registers through, the located artifact, the host loader, the launch startup
 * policy, the running JVM feature, the loaded-class snapshot of this install phase and the reviewed
 * generation admission bound to the host.
 *
 * <p>The startup policy is the launch snapshot, never a re-read of {@code config.json}: a hook that
 * re-read the home directory could admit or refuse differently from the agent that gated it.</p>
 *
 * @param instrumentation the instrumentation the hook registers through
 * @param artifact the located host artifact
 * @param hostLoader the host class loader
 * @param policy the launch startup policy, {@code null} for a hook that never consults it
 * @param jvmFeature {@code Runtime.version().feature()} of the running JVM
 * @param loadedClasses the provider of the loaded-class snapshot shared by this install phase
 * @param declaredGeneration the reviewed generation the launch admission bound to this host, empty
 *     when admission bound none
 * @param attachmentMode how the agent was attached (premain vs agentmain)
 */
public record InstallContext(
        Instrumentation instrumentation,
        Path artifact,
        ClassLoader hostLoader,
        RuntimeStartupConfig policy,
        int jvmFeature,
        LoadedClassSnapshot loadedClasses,
        Optional<String> declaredGeneration,
        AttachmentMode attachmentMode) {

    /**
     * Creates a new {@code InstallContext} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param hostLoader the hostLoader
     * @param policy the policy
     * @param jvmFeature the jvmFeature
     * @param loadedClasses the loadedClasses
     * @param declaredGeneration the declaredGeneration
     * @param attachmentMode how the agent was attached
     */
    public InstallContext {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(loadedClasses, "loadedClasses");
        Objects.requireNonNull(declaredGeneration, "declaredGeneration");
        Objects.requireNonNull(attachmentMode, "attachmentMode");
    }

    /**
     * Creates a new {@code InstallContext} instance assuming {@link AttachmentMode#PREMAIN}.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param hostLoader the hostLoader
     * @param policy the policy
     * @param jvmFeature the jvmFeature
     * @param loadedClasses the loadedClasses
     * @param declaredGeneration the declaredGeneration
     */
    public InstallContext(
            final Instrumentation instrumentation,
            final Path artifact,
            final ClassLoader hostLoader,
            final RuntimeStartupConfig policy,
            final int jvmFeature,
            final LoadedClassSnapshot loadedClasses,
            final Optional<String> declaredGeneration) {
        this(
                instrumentation,
                artifact,
                hostLoader,
                policy,
                jvmFeature,
                loadedClasses,
                declaredGeneration,
                AttachmentMode.PREMAIN);
    }

    /**
     * Builds a context that carries no declared generation, for a caller whose host was admitted by
     * digest alone.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param artifact the located host artifact
     * @param hostLoader the host class loader
     * @param policy the launch startup policy, {@code null} for a hook that never consults it
     * @param jvmFeature {@code Runtime.version().feature()} of the running JVM
     * @param loadedClasses the provider of the loaded-class snapshot shared by this install phase
     */
    public InstallContext(
            final Instrumentation instrumentation,
            final Path artifact,
            final ClassLoader hostLoader,
            final RuntimeStartupConfig policy,
            final int jvmFeature,
            final LoadedClassSnapshot loadedClasses) {
        this(
                instrumentation,
                Objects.requireNonNull(artifact, "artifact"),
                hostLoader,
                policy,
                jvmFeature,
                loadedClasses,
                Optional.empty());
    }

    /**
     * Builds a context that samples the loaded classes on its own, for a caller outside an install
     * phase pass such as a focused test.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param artifact the located host artifact
     * @param hostLoader the host class loader
     * @param policy the launch startup policy, {@code null} for a hook that never consults it
     * @param jvmFeature {@code Runtime.version().feature()} of the running JVM
     */
    public InstallContext(
            final Instrumentation instrumentation,
            final Path artifact,
            final ClassLoader hostLoader,
            final RuntimeStartupConfig policy,
            final int jvmFeature) {
        this(
                instrumentation,
                Objects.requireNonNull(artifact, "artifact"),
                hostLoader,
                policy,
                jvmFeature,
                new LoadedClassSnapshot(instrumentation));
    }

    /**
     * Facts for a hook whose selectors were already verified upstream and which does not read raw
     * reference bytes from a host JAR archive.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param hostLoader the host class loader
     * @return a context with no startup policy and no host artifact JAR
     */
    public static InstallContext withoutArtifact(final Instrumentation instrumentation, final ClassLoader hostLoader) {
        return withoutArtifact(instrumentation, hostLoader, null, AttachmentMode.PREMAIN);
    }

    /**
     * Facts for a hook whose selectors were already verified upstream and which optionally reuses a
     * pre-captured {@link LoadedClassIndex}.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param hostLoader the host class loader
     * @param loadedClasses optional pre-captured loaded-class index
     * @return a context with no startup policy and no host artifact JAR
     */
    public static InstallContext withoutArtifact(
            final Instrumentation instrumentation, final ClassLoader hostLoader, final LoadedClassIndex loadedClasses) {
        return withoutArtifact(instrumentation, hostLoader, loadedClasses, AttachmentMode.PREMAIN);
    }

    /**
     * Facts for a hook whose selectors were already verified upstream, with an explicit
     * {@link LoadedClassIndex} and {@link AttachmentMode}.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param hostLoader the host class loader
     * @param loadedClasses optional pre-captured loaded-class index
     * @param attachmentMode how the agent was attached
     * @return a context with no startup policy and no host artifact JAR
     */
    public static InstallContext withoutArtifact(
            final Instrumentation instrumentation,
            final ClassLoader hostLoader,
            final LoadedClassIndex loadedClasses,
            final AttachmentMode attachmentMode) {
        return new InstallContext(
                instrumentation,
                null,
                hostLoader,
                null,
                Runtime.version().feature(),
                new LoadedClassSnapshot(instrumentation, loadedClasses),
                Optional.empty(),
                attachmentMode);
    }

    /**
     * Returns a copy of this context with the given {@link AttachmentMode}.
     *
     * @param mode how the agent was attached
     * @return copy with updated attachment mode
     */
    public InstallContext withAttachmentMode(final AttachmentMode mode) {
        return new InstallContext(
                instrumentation, artifact, hostLoader, policy, jvmFeature, loadedClasses, declaredGeneration, mode);
    }

    /**
     * @param environment the environment of a hook that has already established its host
     * @return the context carrying the launch startup policy snapshot and this phase's
     *     loaded-class snapshot
     * @throws java.util.NoSuchElementException when no host is located yet
     */
    public static InstallContext of(final HookEnvironment environment) {
        final var host = environment.host().orElseThrow();
        return new InstallContext(
                environment.instrumentation(),
                host.artifact(),
                host.classLoader(),
                environment.plan().policy(),
                Runtime.version().feature(),
                environment.loadedClassSnapshot(),
                environment.admittedRuntimeGeneration());
    }

    /**
     * Resolves a hook profile from the bound generation first and falls back to the artifact digest.
     *
     * <p>Checking the declared generation first avoids repeated whole-JAR digest lookups on every hook
     * when launch admission already bound a reviewed generation.</p>
     *
     * @param exact resolves a profile from an exact reviewed artifact digest
     * @param generation resolves a profile from a reviewed Cubism version string
     * @param <P> the profile type the hook installs with
     * @return the bound generation profile, else the exact digest profile, else empty
     * @throws java.io.IOException when the host artifact cannot be measured
     */
    public <P> Optional<P> hostProfile(
            final Function<HostArtifactDigest, Optional<P>> exact, final Function<String, Optional<P>> generation)
            throws java.io.IOException {
        Objects.requireNonNull(exact, "exact");
        Objects.requireNonNull(generation, "generation");
        if (declaredGeneration.isPresent()) {
            final Optional<P> byGeneration = generation.apply(declaredGeneration.get());
            if (byGeneration.isPresent()) {
                return byGeneration;
            }
        }
        return exact.apply(HostArtifactDigestCache.cached(artifact));
    }

    /**
     * Facts for a hook whose own switch is a system property or preference and which therefore declares
     * {@link PolicyCheck#SKIP}; the resulting context carries no startup policy.
     *
     * @param instrumentation the instrumentation the hook registers through
     * @param artifact the located host artifact
     * @param hostLoader the host class loader
     * @return a context without a startup policy
     */
    public static InstallContext of(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader hostLoader) {
        return new InstallContext(
                instrumentation, artifact, hostLoader, null, Runtime.version().feature());
    }

    /** @return the loaded-class snapshot of this install phase, sampled on first use */
    public LoadedClassIndex loadedClassIndex() {
        return loadedClasses.current();
    }

    /**
     * Drops the loaded-class snapshot of this install phase only when it cannot answer for every
     * class in {@code types}. A hook that defined nothing new keeps the sample the phase already
     * paid for.
     *
     * @param types the classes the calling hook defined or loaded
     */
    public void invalidateLoadedClassesUnlessContains(final Iterable<Class<?>> types) {
        loadedClasses.invalidateUnlessContains(types);
    }
}
