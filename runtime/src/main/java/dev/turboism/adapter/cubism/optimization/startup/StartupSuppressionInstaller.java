package dev.turboism.adapter.cubism.optimization.startup;

import dev.turboism.adapter.bytecode.RuntimeTransformerLifecycle;
import dev.turboism.adapter.cubism.optimization.OwnedInstrumentation;
import dev.turboism.adapter.cubism.weaving.LoadedClassIndex;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Synchronous premain-only admission and lifecycle for bounded Cubism startup suppression. */
public final class StartupSuppressionInstaller {

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(StartupSuppressionProfile.targetClasses(), version -> version);

    private StartupSuppressionInstaller() {}

    /**
     * Locates the single host artifact admitted from the startup class path.
     *
     * @param classPath process class path to inspect
     * @param workingDirectory directory used to resolve relative entries
     * @return the located host artifact, or empty when admission is ambiguous or unavailable
     */
    public static java.util.Optional<Path> locateHostArtifact(final String classPath, final Path workingDirectory) {
        final StartupHostArtifactLocator.Result located =
                StartupHostArtifactLocator.locate(classPath, workingDirectory);
        return located.status() == StartupHostArtifactLocator.Status.FOUND
                ? java.util.Optional.of(located.artifact())
                : java.util.Optional.empty();
    }

    /**
     * Admits or refuses bounded Cubism startup suppression, and installs the class-file
     * transformer when every admission gate passes.
     *
     * <p>Runs synchronously during premain, before the target class is loaded. The gates,
     * in order: the loaded policy must actually request suppression and not be in safe
     * mode; the attachment must be premain, never agentmain; the host artifact must be
     * locatable, readable, and digest-match a reviewed profile; and the target class must
     * not already be loaded. Any gate that fails returns a completed installation with the
     * matching status and touches nothing.</p>
     *
     * <p>Fails closed throughout: an unreadable or unreviewed artifact, or a transformer
     * that could not be added, is reported as a status rather than thrown. Diagnostic
     * codes are pushed to the consumer, whose own exceptions are swallowed so reporting
     * can never disturb official startup.</p>
     *
     * @param mode             how the agent was attached; only {@code PREMAIN} is admitted
     * @param instrumentation  the JVM instrumentation used to add and later remove the transformer
     * @param turboismHome     Turboism home directory the startup policy is loaded from
     * @param classPath        class path searched for the Cubism host artifact; may be {@code null}
     * @param workingDirectory directory the artifact search is anchored at
     * @param diagnostic       sink for diagnostic codes; exceptions it throws are ignored
     * @return an installation carrying the outcome status and the loaded policy; when the
     *     status is {@code INSTALLED} it also owns the transformer and removes it on close
     * @throws NullPointerException when any argument other than {@code classPath} is {@code null}
     */
    public static Installation install(
            final AttachmentMode mode,
            final Instrumentation instrumentation,
            final Path turboismHome,
            final String classPath,
            final Path workingDirectory,
            final Consumer<String> diagnostic) {
        return install(mode, instrumentation, turboismHome, classPath, workingDirectory, false, diagnostic);
    }

    /**
     * Admits or refuses bounded Cubism startup suppression with an optional session-only Safe Mode
     * override that takes effect without mutating {@code config.json}.
     *
     * @param mode how the agent was attached; only {@code PREMAIN} is admitted
     * @param instrumentation the JVM instrumentation used to add and later remove the transformer
     * @param turboismHome Turboism home directory the startup policy is loaded from
     * @param classPath class path searched for the Cubism host artifact; may be {@code null}
     * @param workingDirectory directory the artifact search is anchored at
     * @param sessionSafeMode whether the launch requested a session-only Safe Mode override
     * @param diagnostic sink for diagnostic codes; exceptions it throws are ignored
     * @return an installation carrying the outcome status and the effective startup policy
     * @throws NullPointerException when any argument other than {@code classPath} is {@code null}
     */
    public static Installation install(
            final AttachmentMode mode,
            final Instrumentation instrumentation,
            final Path turboismHome,
            final String classPath,
            final Path workingDirectory,
            final boolean sessionSafeMode,
            final Consumer<String> diagnostic) {
        return install(
                mode, instrumentation, turboismHome, classPath, workingDirectory, sessionSafeMode, null, diagnostic);
    }

    /**
     * Admits or refuses bounded Cubism startup suppression while sharing a phase-scoped
     * {@link HostArtifactContext} so subsequent premain contributors reuse the located host
     * artifact path, digest, and verified identity probe.
     *
     * @param mode how the agent was attached; only {@code PREMAIN} is admitted
     * @param instrumentation the JVM instrumentation used to add and later remove the transformer
     * @param turboismHome Turboism home directory the startup policy is loaded from
     * @param classPath class path searched for the Cubism host artifact; may be {@code null}
     * @param workingDirectory directory the artifact search is anchored at
     * @param sessionSafeMode whether the launch requested a session-only Safe Mode override
     * @param hostContext optional shared phase-scoped host artifact context, or {@code null}
     * @param diagnostic sink for diagnostic codes; exceptions it throws are ignored
     * @return an installation carrying the outcome status and the effective startup policy
     * @throws NullPointerException when any argument other than {@code classPath} or {@code hostContext} is {@code null}
     */
    public static Installation install(
            final AttachmentMode mode,
            final Instrumentation instrumentation,
            final Path turboismHome,
            final String classPath,
            final Path workingDirectory,
            final boolean sessionSafeMode,
            final HostArtifactContext hostContext,
            final Consumer<String> diagnostic) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(turboismHome, "turboismHome");
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        Objects.requireNonNull(diagnostic, "diagnostic");

        final RuntimeStartupConfig policy =
                RuntimeStartupConfig.load(turboismHome, diagnostic).withSafeModeOverride(sessionSafeMode);
        if (!requested(policy)) {
            return Installation.completed(Status.NOT_REQUESTED, policy);
        }
        if (mode == AttachmentMode.AGENTMAIN) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_AGENTMAIN_REFUSED");
            return Installation.completed(Status.AGENTMAIN_REFUSED, policy);
        }

        final StartupHostArtifactLocator.Result located = hostContext != null
                ? hostContext.locateResult()
                : StartupHostArtifactLocator.locate(classPath, workingDirectory);
        if (located.status() != StartupHostArtifactLocator.Status.FOUND) {
            FatalErrors.reportSafely(
                    diagnostic,
                    "STARTUP_SUPPRESSION_ARTIFACT_" + located.status().name());
            return Installation.completed(Status.ARTIFACT_REJECTED, policy);
        }

        final HostArtifactDigest digest;
        final long digestStartedNanos = System.nanoTime();
        try {
            digest = hostContext != null
                    ? hostContext.digest(located.artifact())
                    : HostArtifactDigestCache.cached(located.artifact());
        } catch (IOException | RuntimeException failure) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_ARTIFACT_UNREADABLE");
            return Installation.completed(Status.ARTIFACT_REJECTED, policy);
        } finally {
            FatalErrors.reportSafely(
                    diagnostic, "STARTUP_SUPPRESSION_ARTIFACT_HASH_MILLIS_" + elapsedMillis(digestStartedNanos));
        }
        final Optional<StartupSuppressionProfile> admitted =
                runtimeProfileForArtifact(located.artifact(), digest, hostContext);
        if (admitted.isEmpty()) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_ARTIFACT_NOT_RUNTIME_ADMITTED");
            return Installation.completed(Status.ARTIFACT_REJECTED, policy);
        }
        final StartupSuppressionProfile profile = admitted.orElseThrow();
        if (targetAlreadyLoaded(instrumentation, profile.targetOwner())) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_TARGET_ALREADY_LOADED");
            return Installation.completed(Status.TARGET_ALREADY_LOADED, policy);
        }

        final AtomicReference<StartupSuppressionClassFileTransformer> reference = new AtomicReference<>();
        final StartupSuppressionClassFileTransformer transformer = new StartupSuppressionClassFileTransformer(
                located.artifact(),
                profile,
                policy,
                ignored -> {
                    final StartupSuppressionClassFileTransformer installed = reference.get();
                    // An owned definition callback must never wait for an active
                    // operation. targetAttempted already makes this transformer
                    // inert; its installation handle removes it at shutdown.
                    if (installed != null && !OwnedInstrumentation.isOwned(instrumentation)) {
                        instrumentation.removeTransformer(installed);
                    }
                },
                diagnostic);
        reference.set(transformer);
        try {
            RuntimeTransformerLifecycle.register(instrumentation, transformer, false);
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_INSTALLED_" + profile.cubismVersion());
            return Installation.installed(policy, instrumentation, transformer);
        } catch (RuntimeException failure) {
            instrumentation.removeTransformer(transformer);
            FatalErrors.reportSafely(diagnostic, "STARTUP_SUPPRESSION_INSTALL_FAILED");
            return Installation.completed(Status.INSTALL_FAILED, policy);
        }
    }

    /**
     * Binds the actual artifact to a reviewed suppression profile through its
     * declared identity plus the pinned target classes. The whole-archive digest
     * attests the snapshot without selecting a version.
     */
    static Optional<StartupSuppressionProfile> runtimeProfileForArtifact(
            final Path artifact, final HostArtifactDigest observedDigest) {
        return runtimeProfileForArtifact(artifact, observedDigest, null);
    }

    private static Optional<StartupSuppressionProfile> runtimeProfileForArtifact(
            final Path artifact, final HostArtifactDigest observedDigest, final HostArtifactContext hostContext) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(observedDigest, "observedDigest");
        final HostIdentityProbe cachedProbe =
                hostContext != null ? hostContext.verifiedProbe(artifact).orElse(null) : null;
        final var resolution = ReviewedHostContract.resolve(artifact, CANDIDATES, cachedProbe);
        if (!(resolution instanceof ReviewedHostContract.Bound<String> bound)
                || !observedDigest.equals(bound.probe().identity().orElseThrow().artifact())) {
            return Optional.empty();
        }
        if (hostContext != null) {
            hostContext.recordVerifiedProbe(artifact, bound.probe());
        }
        return StartupSuppressionProfile.forReviewedVersion(bound.contract(), observedDigest);
    }

    /**
     * Phase-scoped shared context caching the single startup host-artifact path scan, file digest,
     * and verified {@link HostIdentityProbe} across {@code JvmShims} and {@code Phase.PREMAIN}
     * contributors.
     */
    public static final class HostArtifactContext {
        private final String classPath;
        private final Path workingDirectory;
        private final java.util.function.Supplier<StartupHostArtifactLocator.Result> locator;
        private final Object lock = new Object();
        private StartupHostArtifactLocator.Result locatedResult;
        private Path verifiedArtifactPath;
        private HostArtifactDigest verifiedDigest;
        private HostIdentityProbe verifiedProbe;

        private HostArtifactContext(
                final String classPath,
                final Path workingDirectory,
                final java.util.function.Supplier<StartupHostArtifactLocator.Result> locator) {
            this.classPath = classPath == null ? "" : classPath;
            this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
            this.locator = Objects.requireNonNull(locator, "locator");
        }

        /**
         * Creates a new phase-scoped context backed by {@link StartupHostArtifactLocator}.
         *
         * @param classPath process classpath to scan once
         * @param workingDirectory working directory for relative classpath entries
         * @return a fresh phase-scoped context
         */
        public static HostArtifactContext of(final String classPath, final Path workingDirectory) {
            final String normalizedClassPath = classPath == null ? "" : classPath;
            final Path normalizedWorkingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
            return new HostArtifactContext(
                    normalizedClassPath,
                    normalizedWorkingDirectory,
                    () -> StartupHostArtifactLocator.locate(normalizedClassPath, normalizedWorkingDirectory));
        }

        /**
         * Locates the host artifact at most once for this context.
         *
         * @return the located host JAR, or empty when unavailable or ambiguous
         */
        public Optional<Path> locateHostArtifact() {
            final StartupHostArtifactLocator.Result result = locateResult();
            return result.status() == StartupHostArtifactLocator.Status.FOUND
                    ? Optional.of(result.artifact())
                    : Optional.empty();
        }

        StartupHostArtifactLocator.Result locateResult() {
            synchronized (lock) {
                if (locatedResult == null) {
                    locatedResult = locator.get();
                }
                return locatedResult;
            }
        }

        /**
         * Returns the cached digest for {@code artifact} if already computed in this context,
         * otherwise computes and caches it via {@link HostArtifactDigestCache#cached(Path)}.
         *
         * @param artifact host artifact path
         * @return the artifact digest
         * @throws IOException when reading the artifact fails
         */
        public HostArtifactDigest digest(final Path artifact) throws IOException {
            final Path normalized = Objects.requireNonNull(artifact, "artifact")
                    .toAbsolutePath()
                    .normalize();
            synchronized (lock) {
                if (normalized.equals(verifiedArtifactPath) && verifiedDigest != null) {
                    return verifiedDigest;
                }
            }
            final HostArtifactDigest computed = HostArtifactDigestCache.cached(normalized);
            synchronized (lock) {
                if (!normalized.equals(verifiedArtifactPath)) {
                    verifiedArtifactPath = normalized;
                    verifiedProbe = null;
                }
                verifiedDigest = computed;
            }
            return computed;
        }

        /**
         * Returns the cached verified {@link HostIdentityProbe} for {@code artifact}, if present.
         *
         * @param artifact host artifact path
         * @return the cached probe, or empty when none has been verified for {@code artifact}
         */
        public Optional<HostIdentityProbe> verifiedProbe(final Path artifact) {
            final Path normalized = Objects.requireNonNull(artifact, "artifact")
                    .toAbsolutePath()
                    .normalize();
            synchronized (lock) {
                if (normalized.equals(verifiedArtifactPath) && verifiedProbe != null) {
                    return Optional.of(verifiedProbe);
                }
                return Optional.empty();
            }
        }

        /**
         * Records a verified {@link HostIdentityProbe} (and its digest) for {@code artifact} so
         * subsequent contributors in the same phase reuse it.
         *
         * @param artifact host artifact path
         * @param probe verified host identity probe
         */
        public void recordVerifiedProbe(final Path artifact, final HostIdentityProbe probe) {
            final Path normalized = Objects.requireNonNull(artifact, "artifact")
                    .toAbsolutePath()
                    .normalize();
            Objects.requireNonNull(probe, "probe");
            if (!probe.declared() || probe.identity().isEmpty()) {
                return;
            }
            synchronized (lock) {
                verifiedArtifactPath = normalized;
                verifiedProbe = probe;
                verifiedDigest = probe.identity().orElseThrow().artifact();
            }
        }

        /** Clears phase-scoped references when the phase completes. */
        public void clear() {
            synchronized (lock) {
                locatedResult = null;
                verifiedArtifactPath = null;
                verifiedDigest = null;
                verifiedProbe = null;
            }
        }

        String classPath() {
            return classPath;
        }

        Path workingDirectory() {
            return workingDirectory;
        }
    }

    private static boolean requested(final RuntimeStartupConfig policy) {
        return !policy.safeMode()
                && (policy.skipStartupUpdateCheck() || policy.skipStartupSplash() || policy.skipStartupInformation());
    }

    private static boolean targetAlreadyLoaded(final Instrumentation instrumentation, final String targetOwner) {
        final String binaryName = targetOwner.replace('/', '.');
        try {
            return LoadedClassIndex.snapshot(instrumentation).containsName(binaryName);
        } catch (RuntimeException failure) {
            return true;
        }
    }

    private static long elapsedMillis(final long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    /** How the Java agent was attached to the JVM. */
    public enum AttachmentMode {
        /** Attached at JVM launch via {@code -javaagent}; the only admitted mode. */
        PREMAIN,
        /** Attached to a running JVM; always refused, since the target class may already be loaded. */
        AGENTMAIN
    }

    /** Why one {@link #install} attempt did or did not install the transformer. */
    public enum Status {
        /** The loaded startup policy did not request suppression, or safe mode is on. */
        NOT_REQUESTED,
        /** The agent was attached via agentmain; suppression is premain-only. */
        AGENTMAIN_REFUSED,
        /** The host artifact could not be located, read, or digest-matched to a reviewed profile. */
        ARTIFACT_REJECTED,
        /** The target host class was already loaded when admission ran. */
        TARGET_ALREADY_LOADED,
        /** The transformer was added and is active until the installation is closed. */
        INSTALLED,
        /** Admission passed but the transformer could not be added. */
        INSTALL_FAILED
    }

    /**
     * The outcome of {@link #install}: the terminal status and the loaded policy. An
     * {@code INSTALLED} installation owns the transformer and removes it on {@link #close}.
     */
    public static final class Installation implements AutoCloseable {
        private final Status status;
        private final RuntimeStartupConfig policy;
        private final Instrumentation instrumentation;
        private final StartupSuppressionClassFileTransformer transformer;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private Installation(
                final Status status,
                final RuntimeStartupConfig policy,
                final Instrumentation instrumentation,
                final StartupSuppressionClassFileTransformer transformer) {
            this.status = Objects.requireNonNull(status, "status");
            this.policy = Objects.requireNonNull(policy, "policy");
            this.instrumentation = instrumentation;
            this.transformer = transformer;
        }

        private static Installation completed(final Status status, final RuntimeStartupConfig policy) {
            return new Installation(status, policy, null, null);
        }

        private static Installation installed(
                final RuntimeStartupConfig policy,
                final Instrumentation instrumentation,
                final StartupSuppressionClassFileTransformer transformer) {
            return new Installation(Status.INSTALLED, policy, instrumentation, transformer);
        }

        /**
         * @return why suppression was or was not installed; only {@code INSTALLED} means the
         *     transformer is active
         */
        public Status status() {
            return status;
        }

        /**
         * @return the startup policy that was loaded from Turboism home, present whatever the
         *     admission outcome
         */
        public RuntimeStartupConfig policy() {
            return policy;
        }

        /**
         * @return the transformer own outcome name, or {@code "NOT_INSTALLED"} when no
         *     transformer was ever added because admission stopped earlier
         */
        public String transformOutcome() {
            return transformer == null ? "NOT_INSTALLED" : transformer.outcome().name();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true) && transformer != null) {
                instrumentation.removeTransformer(transformer);
            }
        }
    }
}
