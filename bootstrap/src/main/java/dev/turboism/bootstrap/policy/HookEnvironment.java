package dev.turboism.bootstrap.policy;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller;
import dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedBytesCache;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.LoadedClassSnapshot;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything an install-time hook can legitimately see: instrumentation, the
 * located host (once resolved), the preview runtime (once started), agent
 * options, and the admission facts the agent has already established.
 *
 * <p>The agent supplies shared runtime and slice admission. A contributor may
 * additionally prove its own target contract, but cannot widen that admission.
 * Premain hooks inspect their targets before a runtime verdict exists and defer
 * runtime-dependent capability readiness until binding.</p>
 */
public final class HookEnvironment {

    private final Instrumentation instrumentation;
    private final StartupSuppressionInstaller.AttachmentMode attachmentMode;
    private final AgentOptions options;
    private final HostClassLocator.LocatedHost host;
    private final KernelRuntime runtime;
    private final String profile;
    private final CompatibilityResolution hostResolution;
    private final boolean fullRuntimeAdmission;
    private final boolean safeMode;
    private final Path verificationDirectory;
    private final String classPath;
    private final Path workingDirectory;
    private final RuntimeStartupConfig startupPolicy;
    private final OptimizationPlan plan;
    private final LoadedClassSnapshot loadedClasses;
    private final LoadedBytesCache captureCache;
    private final PerformanceProbeStartupTimeline startupTimeline;
    private final StartupSuppressionInstaller.HostArtifactContext hostArtifactContext;

    private HookEnvironment(final Builder builder) {
        this.instrumentation = builder.instrumentation;
        this.attachmentMode = builder.attachmentMode;
        this.options = builder.options;
        this.host = builder.host;
        this.runtime = builder.runtime;
        this.profile = builder.profile;
        this.hostResolution = builder.hostResolution;
        this.fullRuntimeAdmission = builder.fullRuntimeAdmission;
        this.safeMode = builder.safeMode;
        this.verificationDirectory = builder.verificationDirectory;
        this.classPath = builder.classPath;
        this.workingDirectory = builder.workingDirectory;
        this.startupPolicy = builder.startupPolicy;
        this.plan = builder.plan != null ? builder.plan : launchPlan(this.options);
        this.loadedClasses =
                builder.loadedClasses != null ? builder.loadedClasses : new LoadedClassSnapshot(this.instrumentation);
        this.captureCache = builder.captureCache != null ? builder.captureCache : new LoadedBytesCache();
        this.startupTimeline = builder.startupTimeline;
        this.hostArtifactContext = builder.hostArtifactContext != null
                ? builder.hostArtifactContext
                : StartupSuppressionInstaller.HostArtifactContext.of(this.classPath, this.workingDirectory);
    }

    /**
     * Returns a copy of this environment whose instrumentation is wrapped for {@code hookId}.
     *
     * @param hookId hook contributor identifier
     * @return hook-scoped environment
     */
    public HookEnvironment forHook(final String hookId) {
        return builder()
                .instrumentation(HookInstrumentation.wrap(instrumentation, hookId, loadedClasses, captureCache))
                .attachmentMode(attachmentMode)
                .options(options)
                .host(host)
                .runtime(runtime)
                .profile(profile)
                .hostResolution(hostResolution)
                .fullRuntimeAdmission(fullRuntimeAdmission)
                .safeMode(safeMode)
                .verificationDirectory(verificationDirectory)
                .classPath(classPath)
                .workingDirectory(workingDirectory)
                .startupPolicy(startupPolicy)
                .plan(plan)
                .loadedClasses(loadedClasses)
                .captureCache(captureCache)
                .startupTimeline(startupTimeline)
                .hostArtifactContext(hostArtifactContext)
                .build();
    }

    /** Ends this install phase, releasing shared loaded-class, captured-byte, and host-artifact caches. */
    public void endPhase() {
        loadedClasses.endPhase();
        captureCache.endPhase();
        hostArtifactContext.clear();
    }

    /**
     * The loaded-class snapshot every hook of this install phase shares, so one phase pass pays one
     * {@link Instrumentation#getAllLoadedClasses()} enumeration instead of one per hook.
     *
     * <p>The snapshot is sampled on first use and dropped when a hook defines a class it cannot
     * answer for, because the sample taken before that definition cannot contain the class the next
     * hook looks for.</p>
     *
     * @return the shared snapshot of this phase
     */
    public LoadedClassIndex loadedClasses() {
        return loadedClasses.current();
    }

    /** @return the provider of this phase's snapshot, for a hook that must also invalidate it */
    public LoadedClassSnapshot loadedClassSnapshot() {
        return loadedClasses;
    }

    /**
     * Builds the launch {@link InstallContext} for the located host in this environment.
     *
     * @return an install context bound to this environment's instrumentation, host, policy,
     *     loaded-class snapshot, and admitted runtime generation
     */
    public InstallContext installContext() {
        final HostClassLocator.LocatedHost located = host().orElseThrow();
        return new InstallContext(
                instrumentation,
                located.artifact(),
                located.classLoader(),
                startupPolicy,
                Runtime.version().feature(),
                loadedClasses,
                admittedRuntimeGeneration());
    }

    /**
     * One immutable optimization plan shared by every hook of this launch. Built once, where the
     * environment that owns the launch is built; a per-hook copy reuses it instead of reading
     * {@code config.json} again.
     *
     * @return the resolved decisions for this launch
     */
    public OptimizationPlan plan() {
        return plan;
    }

    /**
     * Reads the two configuration snapshots a launch needs - the performance preferences and the
     * fail-closed startup subset - exactly once, and publishes the preference snapshot as the
     * diagnostics seed before any performance hook installs.
     */
    private static OptimizationPlan launchPlan(final AgentOptions options) {
        final Path home = options == null ? null : options.home();
        final OptimizationPlan resolved = OptimizationPlan.resolve(
                dev.turboism.config.NativeOptimizationConfig.load(
                        home, message -> dev.turboism.runtime.log.RuntimeDiagnostics.warn("config", message)),
                home == null ? null : NativeOptimizationPolicy.load(home));
        dev.turboism.config.NativeOptimizationDiagnostics.startup(
                resolved.preferences().settings());
        return resolved;
    }

    /** @return the JVM instrumentation handle */
    public Instrumentation instrumentation() {
        return instrumentation;
    }

    /** @return the agent attachment mode */
    public StartupSuppressionInstaller.AttachmentMode attachmentMode() {
        return attachmentMode;
    }

    /** @return the resolved agent options */
    public AgentOptions options() {
        return options;
    }

    /** @return the located host, present from {@link HookContributor.Phase#HOST_RESOLVED} onward */
    public Optional<HostClassLocator.LocatedHost> host() {
        return Optional.ofNullable(host);
    }

    /** @return the started preview runtime, present only in {@link HookContributor.Phase#RUNTIME_STARTED} */
    public Optional<KernelRuntime> runtime() {
        return Optional.ofNullable(runtime);
    }

    /** @return the reviewed Cubism version profile of the located host, or {@code null} before host resolution */
    public String profile() {
        return profile;
    }

    /** @return whether the located host passed full-runtime admission */
    public boolean fullRuntimeAdmission() {
        return fullRuntimeAdmission;
    }

    /**
     * The compatibility resolution that admitted this host, when the launcher
     * computed one. Hooks must read admission from here instead of deriving
     * eligibility from artifact digests themselves.
     *
     * @return the shared admission verdict, empty before host resolution
     */
    public Optional<CompatibilityResolution> hostResolution() {
        return Optional.ofNullable(hostResolution);
    }

    /**
     * Whether the resolved admission granted a catalog slice. Individual optional
     * capabilities may still be unavailable; consumers must check their own
     * capability evidence and hooks must prove their target contracts.
     *
     * @param sliceId catalog slice key such as {@code "editor-model"}
     * @return {@code true} only when the slice was admitted
     */
    public boolean sliceAdmitted(final String sliceId) {
        return hostResolution != null && hostResolution.slice(sliceId).admitted();
    }

    /**
     * Whether the contract bound for one slice admitted a specific capability.
     *
     * <p>Compatibility admission removes capability ids whose declared support
     * conditions the binding did not satisfy, so a hook that installs on behalf of
     * a capability asks here instead of restating the reviewed version range that
     * the capability's record already declares. A host without a resolution, or a
     * slice without a bound contract, answers {@code false}.</p>
     *
     * @param sliceId catalog slice key such as {@code "protected-export"}
     * @param capabilityId capability id the slice's record declares
     * @return {@code true} only when the bound contract admitted the capability
     */
    public boolean capabilityAdmitted(final String sliceId, final String capabilityId) {
        Objects.requireNonNull(sliceId, "sliceId");
        Objects.requireNonNull(capabilityId, "capabilityId");
        return hostResolution != null
                && hostResolution
                        .contractFor(sliceId)
                        .map(contract -> contract.capabilities().contains(capabilityId))
                        .orElse(false);
    }

    /**
     * Allows a runtime hook to attempt its own target proof for one admitted slice.
     * Contributors using this gate must verify actual transformation and withdraw
     * dependent capabilities on failure before plugin initialization.
     *
     * @param sliceId slice identifier to check for runtime admission
     * @return {@code true} when the slice is admitted for runtime installation
     */
    public boolean runtimeSliceAdmitted(final String sliceId) {
        return hostResolution == null
                ? ordinaryReviewedRuntimeAdmitted()
                : hostResolution.runtimeAdmitted() && sliceAdmitted(sliceId);
    }

    /** @return whether the runtime is both reviewed-admitted and full-runtime admitted for the host profile */
    public boolean ordinaryReviewedRuntimeAdmitted() {
        return fullRuntimeAdmission && profile != null && ReviewedHostArtifacts.admitsFullRuntime(profile);
    }

    /**
     * Whether the compatibility resolution bound every admitted slice to the
     * host's declared reviewed generation. Only a repacked artifact whose
     * declared identity is a reviewed runtime generation — and whose entire
     * selector surface verified against that generation's records — reaches
     * {@code true}; unknown declared versions and partially bound resolutions
     * stay {@code false}.
     *
     * @return whether runtime hooks may treat the host as its declared generation
     */
    public boolean declaredGenerationBound() {
        return hostResolution != null && hostResolution.declaredGenerationBound();
    }

    /**
     * The gate runtime-phase hooks install under: byte-exact reviewed hosts as
     * before, plus compatibility hosts whose Editor-model contract bound the
     * declared reviewed generation. Independent Core and optional UI bindings do not
     * change that Editor contract. Hooks still verify their own selectors at
     * install time — this gate only decides whether they are attempted at all.
     *
     * @return whether runtime-installed hooks may run on this host
     */
    public boolean hookRuntimeAdmitted() {
        return ordinaryReviewedRuntimeAdmitted()
                || (hostResolution != null
                        && hostResolution.runtimeAdmitted()
                        && hostResolution
                                .contractFor("editor-model")
                                .map(dev.turboism.mapping.verification.contract.SliceContract::declaredGenerationBound)
                                .orElse(false));
    }

    /**
     * The reviewed generation runtime hooks bind profiles to: the declared
     * version on exact hosts, or the declared reviewed generation a compatible
     * host fully bound. Empty on compatibility sessions bound to foreign or
     * unreviewed generations — digest-keyed profiles must not answer those.
     *
     * @return the generation to resolve hook profiles by, or empty
     */
    public Optional<String> admittedRuntimeGeneration() {
        if (ordinaryReviewedRuntimeAdmitted()) {
            return Optional.ofNullable(profile);
        }
        if (hookRuntimeAdmitted()) {
            return hostResolution
                    .contractFor("editor-model")
                    .map(dev.turboism.mapping.verification.contract.SliceContract::sourceVersion);
        }
        return Optional.empty();
    }

    /**
     * Resolves a digest-keyed hook profile: the exact reviewed artifact first, then the reviewed
     * generation the admission bound.
     *
     * <p>A compatibility session reaches the generation branch only when every admitted slice
     * verified against that generation's records, so the profile it returns carries the selector
     * surface the loaded jar actually proved. The installer still proves the target shape against
     * the loaded bytes and refuses a mismatch, so a merely similar repack gains no hook.</p>
     *
     * <p>An unreviewed or partially bound compatibility session, and an exact host whose profile
     * does not cover its generation, answer empty and the hook refuses to install.</p>
     *
     * @param artifact digest of the host jar actually loaded
     * @param exact resolves a profile from an exact reviewed artifact digest
     * @param generation resolves a profile from a reviewed Cubism version string
     * @return the exact profile, else the admitted generation's profile, else empty
     * @param <P>> generic type parameter
     */
    public <P> Optional<P> hostProfile(
            final HostArtifactDigest artifact,
            final java.util.function.Function<HostArtifactDigest, Optional<P>> exact,
            final java.util.function.Function<String, Optional<P>> generation) {
        return hostProfile(artifact, admittedRuntimeGeneration(), exact, generation);
    }

    /**
     * The one compatibility-host fallback rule: the exact reviewed artifact first, then the declared
     * reviewed generation the caller's admission bound.
     *
     * <p>Two callers need this rule, and neither may restate it. The agent gates a contributor through
     * this environment. A verified installer gates and resolves through the
     * {@link InstallContext} built from that environment. An empty generation leaves the digest as the
     * only selector.</p>
     *
     * @param artifact digest of the host jar actually loaded
     * @param declaredGeneration reviewed generation the caller's admission bound, or empty
     * @param exact resolves a profile from an exact reviewed artifact digest
     * @param generation resolves a profile from a reviewed Cubism version string
     * @return the exact profile, else the bound generation's profile, else empty
     * @param <P>> generic type parameter
     */
    public static <P> Optional<P> hostProfile(
            final HostArtifactDigest artifact,
            final Optional<String> declaredGeneration,
            final java.util.function.Function<HostArtifactDigest, Optional<P>> exact,
            final java.util.function.Function<String, Optional<P>> generation) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(declaredGeneration, "declaredGeneration");
        Objects.requireNonNull(exact, "exact");
        Objects.requireNonNull(generation, "generation");
        final Optional<P> resolved = exact.apply(artifact);
        return resolved.isPresent() ? resolved : declaredGeneration.flatMap(generation);
    }

    /**
     * Creates one slice's member resolver honouring the admission mode: the
     * exact reviewed path keeps its byte-pinned manifest, while a
     * compatibility-bound slice re-binds the catalog-pinned record through its
     * {@link dev.turboism.mapping.verification.contract.SliceContract}.
     *
     * @param factory the slice's resolver factory
     * @param recordFileName record to use when no compatibility contract exists
     * @param sliceId the catalog slice key the resolver belongs to
     * @return the verified member resolver for this slice
     * @throws java.io.IOException when the record cannot be extracted or verified
     */
    public dev.turboism.mapping.verification.resolver.VerifiedMemberResolver sliceResolver(
            final dev.turboism.mapping.verification.resolver.SliceResolverFactory factory,
            final String recordFileName,
            final String sliceId)
            throws java.io.IOException {
        final var located = host().orElseThrow();
        final var contract = hostResolution != null
                ? hostResolution.contractFor(sliceId)
                : java.util.Optional.<dev.turboism.mapping.verification.contract.SliceContract>empty();
        if (contract.isPresent() && contract.orElseThrow().compatible()) {
            return factory.createCompatible(
                    verificationRecord(contract.orElseThrow().recordFileName()),
                    located.artifact(),
                    located.classLoader(),
                    contract.orElseThrow());
        }
        return factory.create(verificationRecord(recordFileName), located.artifact(), located.classLoader());
    }

    /** @return whether startup suppression detected safe mode */
    public boolean safeMode() {
        return safeMode;
    }

    /** @return the directory verification records were extracted into */
    public Path verificationDirectory() {
        return verificationDirectory;
    }

    /**
     * Extracts an embedded verification record into the verification
     * directory and returns its path. Fail-closed: a missing embedded record
     * aborts the caller's install exactly like the pre-registry agent did.
     *
     * @param fileName the record file packaged under
     *     {@code META-INF/turboism/verification/}
     * @return the extracted record path
     * @throws java.io.IOException when the embedded record is missing
     */
    public Path verificationRecord(final String fileName) throws java.io.IOException {
        return extractVerificationRecord(verificationDirectory, fileName);
    }

    /**
     * Extracts {@code fileName} from {@code META-INF/turboism/verification/}
     * into {@code verificationDirectory}. Fail-closed: a missing embedded
     * record aborts the caller.
     *
     * @param verificationDirectory destination directory for extracted records
     * @param fileName embedded verification record file name
     * @return normalized path to the extracted verification record
     * @throws java.io.IOException if the embedded record is missing or cannot be written
     */
    public static synchronized Path extractVerificationRecord(final Path verificationDirectory, final String fileName)
            throws java.io.IOException {
        final String resource = "/META-INF/turboism/verification/" + fileName;
        final Path target =
                verificationDirectory.resolve(fileName).toAbsolutePath().normalize();
        final byte[] expected;
        try (java.io.InputStream source = HookEnvironment.class.getResourceAsStream(resource)) {
            if (source == null) {
                throw new java.io.IOException("Embedded Cubism verification record is missing");
            }
            expected = source.readAllBytes();
        }
        // Skip rewriting unchanged records to avoid redundant disk I/O and antivirus scans on startup.
        if (java.nio.file.Files.isRegularFile(target)
                && java.nio.file.Files.size(target) == expected.length
                && java.util.Arrays.equals(java.nio.file.Files.readAllBytes(target), expected)) {
            return target;
        }
        java.nio.file.Files.createDirectories(target.getParent());
        java.nio.file.Files.write(target, expected);
        return target;
    }

    /** @return the process classpath used to locate the host artifact in premain */
    public String classPath() {
        return classPath;
    }

    /** @return the process working directory used to locate the host artifact in premain */
    public Path workingDirectory() {
        return workingDirectory;
    }

    /** @return the loaded startup policy, {@code null} when unavailable */
    public RuntimeStartupConfig startupPolicy() {
        return startupPolicy;
    }

    /** @return the startup timeline recorder when the performance probe is enabled, empty otherwise */
    public Optional<PerformanceProbeStartupTimeline> startupTimeline() {
        return Optional.ofNullable(startupTimeline);
    }

    /**
     * Locates the host artifact on the process classpath for premain-phase hooks.
     *
     * @return the host JAR when it can be resolved without loading host classes
     */
    public Optional<Path> locateHostArtifact() {
        return hostArtifactContext.locateHostArtifact();
    }

    /**
     * Resolves a reviewed host contract against {@code hostArtifact}, reusing any phase-scoped
     * verified host identity probe while preserving fail-closed digest attestation.
     *
     * @param hostArtifact the located host JAR
     * @param candidates reviewed candidate contracts for this hook
     * @param <T> contract profile type
     * @return bound or refused contract resolution
     */
    public <T> ReviewedHostContract.Resolution<T> resolveHostContract(
            final Path hostArtifact, final List<ReviewedHostContract.Candidate<T>> candidates) {
        Objects.requireNonNull(hostArtifact, "hostArtifact");
        Objects.requireNonNull(candidates, "candidates");
        final HostIdentityProbe verifiedProbe =
                hostArtifactContext.verifiedProbe(hostArtifact).orElse(null);
        final ReviewedHostContract.Resolution<T> resolution =
                ReviewedHostContract.resolve(hostArtifact, candidates, verifiedProbe);
        if (resolution instanceof ReviewedHostContract.Bound<T> bound) {
            hostArtifactContext.recordVerifiedProbe(hostArtifact, bound.probe());
        }
        return resolution;
    }

    /**
     * Creates a new {@link HookEnvironment} builder.
     *
     * @return empty builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /** Fluent builder for {@link HookEnvironment}. */
    public static final class Builder {
        private Instrumentation instrumentation;
        private StartupSuppressionInstaller.AttachmentMode attachmentMode =
                StartupSuppressionInstaller.AttachmentMode.AGENTMAIN;
        private AgentOptions options;
        private HostClassLocator.LocatedHost host;
        private KernelRuntime runtime;
        private String profile;
        private CompatibilityResolution hostResolution;
        private boolean fullRuntimeAdmission;
        private boolean safeMode;
        private Path verificationDirectory;
        private String classPath = "";
        private Path workingDirectory = Path.of(".");
        private RuntimeStartupConfig startupPolicy;
        private OptimizationPlan plan;
        private LoadedClassSnapshot loadedClasses;
        private LoadedBytesCache captureCache;
        private PerformanceProbeStartupTimeline startupTimeline;
        private StartupSuppressionInstaller.HostArtifactContext hostArtifactContext;

        /**
         * @param value optimization plan
         * @return this builder
         */
        public Builder plan(final OptimizationPlan value) {
            this.plan = value;
            return this;
        }

        /**
         * @param value instrumentation
         * @return this builder
         */
        public Builder instrumentation(final Instrumentation value) {
            this.instrumentation = value;
            return this;
        }

        /**
         * @param value attachment mode
         * @return this builder
         */
        public Builder attachmentMode(final StartupSuppressionInstaller.AttachmentMode value) {
            this.attachmentMode = Objects.requireNonNull(value, "attachmentMode");
            return this;
        }

        /**
         * @param value agent options
         * @return this builder
         */
        public Builder options(final AgentOptions value) {
            this.options = value;
            return this;
        }

        /**
         * @param value located host
         * @return this builder
         */
        public Builder host(final HostClassLocator.LocatedHost value) {
            this.host = value;
            return this;
        }

        /**
         * @param value kernel runtime
         * @return this builder
         */
        public Builder runtime(final KernelRuntime value) {
            this.runtime = value;
            return this;
        }

        /**
         * @param value profile identifier
         * @return this builder
         */
        public Builder profile(final String value) {
            this.profile = value;
            return this;
        }

        /**
         * @param value host resolution
         * @return this builder
         */
        public Builder hostResolution(final CompatibilityResolution value) {
            this.hostResolution = value;
            return this;
        }

        /**
         * @param value admission flag
         * @return this builder
         */
        public Builder fullRuntimeAdmission(final boolean value) {
            this.fullRuntimeAdmission = value;
            return this;
        }

        /**
         * @param value safe-mode flag
         * @return this builder
         */
        public Builder safeMode(final boolean value) {
            this.safeMode = value;
            return this;
        }

        /**
         * @param value verification directory
         * @return this builder
         */
        public Builder verificationDirectory(final Path value) {
            this.verificationDirectory = value;
            return this;
        }

        /**
         * @param value classpath string
         * @return this builder
         */
        public Builder classPath(final String value) {
            this.classPath = value == null ? "" : value;
            return this;
        }

        /**
         * @param value working directory
         * @return this builder
         */
        public Builder workingDirectory(final Path value) {
            this.workingDirectory = Objects.requireNonNull(value, "workingDirectory");
            return this;
        }

        /**
         * @param value startup policy
         * @return this builder
         */
        public Builder startupPolicy(final RuntimeStartupConfig value) {
            this.startupPolicy = value;
            return this;
        }

        /**
         * @param value loaded-class snapshot
         * @return this builder
         */
        public Builder loadedClasses(final LoadedClassSnapshot value) {
            this.loadedClasses = value;
            return this;
        }

        /**
         * @param value capture cache
         * @return this builder
         */
        public Builder captureCache(final LoadedBytesCache value) {
            this.captureCache = value;
            return this;
        }

        /**
         * @param value startup timeline
         * @return this builder
         */
        public Builder startupTimeline(final PerformanceProbeStartupTimeline value) {
            this.startupTimeline = value;
            return this;
        }

        /**
         * @param value host artifact context
         * @return this builder
         */
        public Builder hostArtifactContext(final StartupSuppressionInstaller.HostArtifactContext value) {
            this.hostArtifactContext = value;
            return this;
        }

        /** @return constructed {@link HookEnvironment} */
        public HookEnvironment build() {
            return new HookEnvironment(this);
        }
    }
}
