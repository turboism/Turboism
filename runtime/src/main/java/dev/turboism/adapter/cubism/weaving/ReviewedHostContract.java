package dev.turboism.adapter.cubism.weaving;

import dev.turboism.compatibility.policy.ReviewedCubismReleases;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.CubismEditorReleaseDetector;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.CubismHostIdentity;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.jar.JarFile;

/**
 * Per-hook reviewed-contract binding: which host classes a bytecode hook may touch, and on
 * which declared Cubism generation.
 *
 * <p>A hook contributes one {@link Candidate} per reviewed generation: the profile or target
 * record to bind plus the internal names of every host class the hook's contract touches.
 * {@link #resolve} probes the actual artifact for its declared product/version/build and then
 * binds a candidate only when its target classes exist in the artifact.</p>
 *
 * <p>Identity is the external trust boundary: a reviewed release is admitted by its
 * whole-artifact digest in {@link ReviewedHostArtifacts}, and an unreviewed declaration is
 * admitted only through its own self-consistent Cubism identity. Class bytes are never
 * re-digested here — the weave gates verify the exact method shapes they rewrite, so a
 * changed body refuses that hook alone without a per-class target table.</p>
 *
 * <p>A declaration is mandatory: target classes never substitute for product and version
 * identity. {@code UNREADABLE}, {@code NOT_CUBISM}, {@code DECLARATION_MISSING},
 * {@code DECLARATION_MALFORMED} and {@code DECLARATION_AMBIGUOUS} probes refuse before any
 * class is inspected, so a premain hook can never patch a host whose identity the runtime
 * itself would reject.</p>
 *
 * <p>The observed artifact identity is never rewritten to a reviewed digest: the bound
 * {@link Bound#sourceVersion()} is the reviewed generation the contract was taken from,
 * {@link Bound#probe()} keeps the artifact's own digest, and callers keep passing the real
 * artifact path to the transformers so {@code CodeSource} attestation still binds to the
 * loaded host.</p>
 */
public final class ReviewedHostContract {
    /** Bindings retained for one process; a launch resolves a fixed set of hook contracts. */
    private static final int MAX_CACHED_RESOLUTIONS = 128;

    /** Concrete unmodifiable list classes produced by {@link List#of} and {@link List#copyOf}. */
    private static final Class<?> IMMUTABLE_LIST_12 = List.of(Boolean.TRUE).getClass();

    private static final Class<?> IMMUTABLE_LIST_N = List.of().getClass();

    /**
     * Resolutions already computed in this process, keyed by canonical artifact path, artifact
     * digest and the exact candidate list, so a repeated admission check reads no archive.
     */
    private static final ConcurrentHashMap<ResolutionKey, Resolution<?>> RESOLUTIONS = new ConcurrentHashMap<>(32);

    /** Insertion-order eviction queue bounding {@link #RESOLUTIONS} without locking reads. */
    private static final ConcurrentLinkedQueue<ResolutionKey> RESOLUTION_ORDER = new ConcurrentLinkedQueue<>();

    /** Approximate entry count bounding {@link #RESOLUTIONS} to {@link #MAX_CACHED_RESOLUTIONS}. */
    private static final AtomicInteger RESOLUTION_SIZE = new AtomicInteger();

    /**
     * Identity of one resolution: the artifact's canonical path and digest plus the candidate list.
     * A replaced artifact carries a different digest, so it is resolved again.
     */
    private record ResolutionKey(Path realPath, HostArtifactDigest digest, List<?> candidates) {}

    private ReviewedHostContract() {}

    /**
     * Returns the reviewed artifact a reviewed generation declares.
     *
     * <p>Callers use it to build a digest-keyed hook contract from a bound generation alone; the
     * generation string is never proof of identity, so an unreviewed string answers empty.</p>
     *
     * @param version reviewed Cubism version
     * @return the reviewed artifact for that generation, or empty when the version is not reviewed
     * @throws NullPointerException when {@code version} is null
     */
    public static Optional<HostArtifactDigest> reviewedArtifact(final String version) {
        Objects.requireNonNull(version, "version");
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            if (ReviewedHostArtifacts.cubismVersionOf(artifact)
                    .filter(version::equals)
                    .isPresent()) {
                return Optional.of(artifact);
            }
        }
        return Optional.empty();
    }

    /**
     * One reviewed class method, identified by the constant-pool-independent shape captured
     * by {@link ReviewedMethodShape#read} or its canonical SHA-256 digest.
     *
     * @param owner internal class name, such as {@code "com/live2d/cubism/foo"}
     * @param method method name
     * @param descriptor JVM method descriptor
     * @param expectedShape reviewed semantic instructions, operands, branches and handlers (may be empty when digest-only)
     * @param expectedShapeSha256 canonical 64-character lowercase SHA-256 hex digest of the expected shape
     */
    public record MethodShapeSpec(
            String owner, String method, String descriptor, List<String> expectedShape, String expectedShapeSha256) {
        /**
         * Creates a new {@code MethodShapeSpec} instance.
         *
         * @param owner internal class name
         * @param method method name
         * @param descriptor JVM method descriptor
         * @param expectedShape reviewed semantic instruction tokens (may be empty when digest-only)
         * @param expectedShapeSha256 canonical 64-character lowercase SHA-256 hex digest of the expected shape
         */
        public MethodShapeSpec {
            owner = Requirements.text(owner, "owner");
            method = Requirements.text(method, "method");
            descriptor = Requirements.text(descriptor, "descriptor");
            expectedShape = expectedShape == null ? List.of() : List.copyOf(expectedShape);
            if (expectedShape.isEmpty() && (expectedShapeSha256 == null || expectedShapeSha256.isBlank())) {
                throw new IllegalArgumentException("expectedShape or expectedShapeSha256 must not be empty");
            }
            if (expectedShapeSha256 != null) {
                if (!BytecodeContractTable.isValidShapeSha256(expectedShapeSha256)) {
                    throw new IllegalArgumentException(
                            "expectedShapeSha256 must be a 64-character lowercase hex string: " + expectedShapeSha256);
                }
                if (!expectedShape.isEmpty()
                        && !ReviewedMethodShape.digest(expectedShape).equals(expectedShapeSha256)) {
                    throw new IllegalArgumentException("expectedShapeSha256 does not match expectedShape digest");
                }
            } else {
                expectedShapeSha256 = ReviewedMethodShape.digest(expectedShape);
            }
        }

        /**
         * Creates a method shape spec from an explicit expected shape token list, deriving its SHA-256 digest.
         *
         * @param owner internal class name
         * @param method method name
         * @param descriptor JVM method descriptor
         * @param expectedShape non-empty expected semantic instruction tokens
         */
        public MethodShapeSpec(
                final String owner, final String method, final String descriptor, final List<String> expectedShape) {
            this(owner, method, descriptor, Objects.requireNonNull(expectedShape, "expectedShape"), null);
        }

        /**
         * Creates a digest-only method shape spec without retaining raw instruction tokens in memory.
         *
         * @param owner internal class name
         * @param method method name
         * @param descriptor JVM method descriptor
         * @param expectedShapeSha256 64-character lowercase SHA-256 hex digest
         * @return digest-backed {@link MethodShapeSpec}
         */
        public static MethodShapeSpec ofDigest(
                final String owner, final String method, final String descriptor, final String expectedShapeSha256) {
            return new MethodShapeSpec(
                    owner,
                    method,
                    descriptor,
                    List.of(),
                    Objects.requireNonNull(expectedShapeSha256, "expectedShapeSha256"));
        }

        /**
         * Returns whether {@code observed} matches this spec's expected shape digest.
         *
         * @param observed observed instruction tokens, or {@code null} when method is absent/abstract
         * @return {@code true} when {@code observed} is non-null and its canonical SHA-256 digest matches
         */
        public boolean matches(final List<String> observed) {
            if (observed == null) {
                return false;
            }
            return expectedShapeSha256.equals(ReviewedMethodShape.digest(observed));
        }
    }

    /**
     * Loads {@link MethodShapeSpec} entries from a versioned {@code turboism.bytecode.contract} v1
     * JSON resource in {@code dev.turboism.mapping.verification}.
     *
     * @param contractId bytecode contract resource id
     * @param version reviewed Cubism version (or {@code null} for the base contract)
     * @return immutable list of method shape specs declared with explicit expected shapes
     */
    public static List<MethodShapeSpec> methodShapesFromContract(final String contractId, final String version) {
        return ReviewedMethodShape.methodShapeSpecs(contractId, version);
    }

    /**
     * One reviewed class method signature required during structural candidate selection.
     *
     * @param owner internal class name, such as {@code "com/live2d/cubism/foo"}
     * @param method method name
     * @param descriptor JVM method descriptor
     */
    public record MethodSignatureSpec(String owner, String method, String descriptor) {
        /**
         * Creates a new {@code MethodSignatureSpec} instance.
         *
         * @param owner the owner
         * @param method the method
         * @param descriptor the descriptor
         */
        public MethodSignatureSpec {
            owner = Requirements.text(owner, "owner");
            method = Requirements.text(method, "method");
            descriptor = Requirements.text(descriptor, "descriptor");
        }
    }

    /**
     * One reviewed generation of a hook contract.
     *
     * @param version reviewed Cubism version this contract was recovered from
     * @param contract the profile/target object the hook installs with
     * @param targetClasses internal names of every host class the hook rewrites or reads
     * @param methodShapes reviewed target-method shapes that gate the weave on an unreviewed
     *     build; empty keeps the declared-release rule
     * @param requiredMethods exact method declarations disambiguating obfuscated class collisions
     * @param <T> the element or value type
     */
    public record Candidate<T>(
            String version,
            T contract,
            List<String> targetClasses,
            List<MethodShapeSpec> methodShapes,
            List<MethodSignatureSpec> requiredMethods) {
        /**
         * Creates a new {@code Candidate} instance.
         *
         * @param version the version
         * @param contract the contract
         * @param targetClasses the target classes
         * @param methodShapes the method shapes
         * @param requiredMethods the required methods
         */
        public Candidate {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(contract, "contract");
            targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
            methodShapes = List.copyOf(Objects.requireNonNull(methodShapes, "methodShapes"));
            requiredMethods = List.copyOf(Objects.requireNonNull(requiredMethods, "requiredMethods"));
            if (targetClasses.isEmpty()) {
                throw new IllegalArgumentException("a candidate must name at least one target class");
            }
            for (final MethodShapeSpec shape : methodShapes) {
                if (!targetClasses.contains(shape.owner())) {
                    throw new IllegalArgumentException(
                            "method shape owner " + shape.owner() + " is not a declared target class");
                }
            }
            for (final MethodSignatureSpec required : requiredMethods) {
                if (!targetClasses.contains(required.owner())) {
                    throw new IllegalArgumentException(
                            "required method owner " + required.owner() + " is not a declared target class");
                }
            }
        }

        /**
         * A candidate that binds on its declared generation alone.
         *
         * @param version the version
         * @param contract the contract
         * @param targetClasses the target classes
         */
        public Candidate(final String version, final T contract, final List<String> targetClasses) {
            this(version, contract, targetClasses, List.of(), List.of());
        }

        /**
         * A candidate that pairs declared targets with reviewed method shapes.
         *
         * @param version the version
         * @param contract the contract
         * @param targetClasses the target classes
         * @param methodShapes the method shapes
         */
        public Candidate(
                final String version,
                final T contract,
                final List<String> targetClasses,
                final List<MethodShapeSpec> methodShapes) {
            this(version, contract, targetClasses, methodShapes, List.of());
        }
    }

    /**
     * The outcome of {@link #resolve}: either one bound contract or a refusal.
     *
     * @param <T> the element or value type
     */
    public sealed interface Resolution<T> permits Bound, Refused {}

    /**
     * The single contract the artifact proved.
     *
     * @param sourceVersion reviewed generation the bound contract was recovered from
     *     (the host's declared version only when the host is that generation)
     * @param contract the verified profile/target object
     * @param probe the host identity probe, including the artifact's own digest
     * @param matchedVersions every candidate version whose target classes were present
     * @param declaredRelease whether the host declared a reviewed version+build
     * @param <T> the element or value type
     */
    public record Bound<T>(
            String sourceVersion,
            T contract,
            HostIdentityProbe probe,
            List<String> matchedVersions,
            boolean declaredRelease)
            implements Resolution<T> {
        /**
         * Creates a new {@code Bound} instance.
         *
         * @param sourceVersion the source version
         * @param contract the contract
         * @param probe the probe
         * @param matchedVersions the matched versions
         * @param declaredRelease whether declared release is enabled
         */
        public Bound {
            Objects.requireNonNull(sourceVersion, "sourceVersion");
            Objects.requireNonNull(contract, "contract");
            Objects.requireNonNull(probe, "probe");
            matchedVersions = List.copyOf(matchedVersions);
        }

        /**
         * Checks that subsequent reference reads still came from the bound snapshot.
         * Installers call this after preparing their targets and before publishing callbacks.
         *
         * @param artifact the actual host artifact used to prepare the installation
         * @throws IOException if the artifact cannot be read
         * @throws IllegalStateException if it differs from the probed artifact
         */
        public void requireUnchanged(final Path artifact) throws IOException {
            if (!probe.identity().orElseThrow().artifact().equals(HostArtifactDigestCache.verifyCached(artifact))) {
                throw new IllegalStateException("host artifact changed after contract binding");
            }
        }
    }

    /**
     * A fail-closed verdict carrying a bounded diagnostic reason.
     *
     * @param <T> the element or value type
     * @param reason the reason
     */
    public record Refused<T>(String reason) implements Resolution<T> {
        /**
         * Creates a new {@code Refused} instance.
         *
         * @param reason the reason
         */
        public Refused {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Builds one candidate per reviewed version from a version-keyed target-class table.
     *
     * @param targets version to declared target internal names
     * @param contractFor contract factory for each version
     * @return candidates in the table's iteration order
     * @param <T> the element or value type
     */
    public static <T> List<Candidate<T>> candidates(
            final Map<String, List<String>> targets, final Function<String, T> contractFor) {
        return candidates(targets, contractFor, version -> List.of());
    }

    /**
     * Builds one candidate per reviewed version with optional method-shape evidence.
     *
     * @param targets version to declared target internal names
     * @param contractFor contract factory for each version
     * @param methodShapesFor method-shape factory for each version; must not return null
     * @return candidates in the table's iteration order
     * @param <T> the element or value type
     */
    public static <T> List<Candidate<T>> candidates(
            final Map<String, List<String>> targets,
            final Function<String, T> contractFor,
            final Function<String, List<MethodShapeSpec>> methodShapesFor) {
        final List<Candidate<T>> candidates = new ArrayList<>(targets.size());
        for (final Map.Entry<String, List<String>> entry : targets.entrySet()) {
            final T contract = contractFor.apply(entry.getKey());
            if (contract != null) {
                candidates.add(new Candidate<>(
                        entry.getKey(),
                        contract,
                        entry.getValue(),
                        Objects.requireNonNull(methodShapesFor.apply(entry.getKey()), "methodShapesFor result")));
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Builds one candidate per reviewed version with required disambiguating method declarations.
     *
     * @param targets version to declared target internal names
     * @param contractFor contract factory for each version
     * @param requiredMethodsFor required method factory for each version; must not return null
     * @return candidates in the table's iteration order
     * @param <T> the element or value type
     */
    public static <T> List<Candidate<T>> candidatesWithMethods(
            final Map<String, List<String>> targets,
            final Function<String, T> contractFor,
            final Function<String, List<MethodSignatureSpec>> requiredMethodsFor) {
        final List<Candidate<T>> candidates = new ArrayList<>(targets.size());
        for (final Map.Entry<String, List<String>> entry : targets.entrySet()) {
            final T contract = contractFor.apply(entry.getKey());
            if (contract != null) {
                candidates.add(new Candidate<>(
                        entry.getKey(),
                        contract,
                        entry.getValue(),
                        List.of(),
                        Objects.requireNonNull(requiredMethodsFor.apply(entry.getKey()), "requiredMethodsFor result")));
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Whether {@link #resolve} bound exactly one contract for the artifact.
     *
     * @param <T> the element or value type
     * @param artifact the artifact
     * @param candidates the candidates
     * @return {@code true} if resolved succeeds
     */
    public static <T> boolean resolved(final Path artifact, final List<Candidate<T>> candidates) {
        return resolve(artifact, candidates) instanceof Bound<T>;
    }

    /**
     * Unwraps a bound contract or throws with the bounded refusal reason.
     * @param feature hook feature name for the exception message
     * @param <T> the element or value type
     * @param resolution the resolution
     * @return the require bound
     */
    public static <T> Bound<T> requireBound(final Resolution<T> resolution, final String feature) {
        if (resolution instanceof Bound<T> bound) {
            return bound;
        }
        throw new IllegalArgumentException(feature + " refused: " + ((Refused<T>) resolution).reason());
    }

    /**
     * Binds the actual artifact to a reviewed contract or refuses with a reason.
     *
     * <p>The verdict is cached per process for the artifact's canonical path, digest and candidate
     * list, so repeated admission checks read the archive once. A replaced artifact carries a
     * different digest and is resolved again.</p>
     *
     * @param artifact the located host artifact (never re-digested into a reviewed one)
     * @param candidates the hook's reviewed contract generations
     * @return the resolution verdict
     * @param <T> the element or value type
     */
    public static <T> Resolution<T> resolve(final Path artifact, final List<Candidate<T>> candidates) {
        return resolve(artifact, candidates, (HostIdentityProbe) null);
    }

    /**
     * Binds the actual artifact to a reviewed contract or refuses with a reason, optionally reusing
     * an already-verified {@link HostIdentityProbe} for the same artifact to avoid redundant
     * identity probing and digest lookups within one startup phase.
     *
     * <p>Integrity protection is never weakened: the bound contract is still verified against the
     * current archive via {@link HostArtifactDigestCache#verifyCached(Path)} before returning.</p>
     *
     * @param artifact the located host artifact (never re-digested into a reviewed one)
     * @param candidates the hook's reviewed contract generations
     * @param verifiedProbe optional previously verified identity probe for {@code artifact}, or {@code null}
     * @return the resolution verdict
     * @param <T> the element or value type
     */
    public static <T> Resolution<T> resolve(
            final Path artifact, final List<Candidate<T>> candidates, final HostIdentityProbe verifiedProbe) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(candidates, "candidates");
        final HostIdentityProbe reusableProbe = verifiedProbe != null
                        && verifiedProbe.declared()
                        && verifiedProbe.identity().isPresent()
                ? verifiedProbe
                : null;
        final ResolutionKey key = reusableProbe != null
                ? resolutionKey(artifact, reusableProbe.identity().orElseThrow().artifact(), candidates)
                : resolutionKey(artifact, candidates);
        if (key != null) {
            final Resolution<T> cached = cachedResolution(key);
            if (cached != null) {
                return cached;
            }
        }
        final Function<Path, HostIdentityProbe> probeFunction =
                reusableProbe != null ? ignored -> reusableProbe : CubismEditorReleaseDetector::probe;
        final Resolution<T> resolution = resolve(artifact, candidates, probeFunction);
        if (key != null) {
            storeResolution(key, resolution);
        }
        return resolution;
    }

    /**
     * Builds the cache key, or {@code null} when the artifact cannot supply a stable identity and
     * the caller must resolve without caching.
     */
    private static ResolutionKey resolutionKey(final Path artifact, final List<?> candidates) {
        try {
            return new ResolutionKey(
                    artifact.toRealPath(), HostArtifactDigestCache.cached(artifact), immutableCandidates(candidates));
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    private static ResolutionKey resolutionKey(
            final Path artifact, final HostArtifactDigest digest, final List<?> candidates) {
        try {
            return new ResolutionKey(artifact.toRealPath(), digest, immutableCandidates(candidates));
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    private static List<?> immutableCandidates(final List<?> candidates) {
        final Class<?> listClass = candidates.getClass();
        if (listClass == IMMUTABLE_LIST_12 || listClass == IMMUTABLE_LIST_N) {
            return candidates;
        }
        return List.copyOf(candidates);
    }

    // Cache keys bind each ResolutionKey to its matching Resolution<T> type.
    @SuppressWarnings("unchecked")
    private static <T> Resolution<T> cachedResolution(final ResolutionKey key) {
        return (Resolution<T>) RESOLUTIONS.get(key);
    }

    private static <T> void storeResolution(final ResolutionKey key, final Resolution<T> resolution) {
        if (RESOLUTIONS.putIfAbsent(key, resolution) != null) {
            return;
        }
        RESOLUTION_ORDER.offer(key);
        if (RESOLUTION_SIZE.incrementAndGet() > MAX_CACHED_RESOLUTIONS) {
            evictOverflowResolutions();
        }
    }

    private static void evictOverflowResolutions() {
        while (RESOLUTION_SIZE.get() > MAX_CACHED_RESOLUTIONS) {
            final ResolutionKey eldest = RESOLUTION_ORDER.poll();
            if (eldest == null) {
                break;
            }
            if (RESOLUTIONS.remove(eldest) != null) {
                RESOLUTION_SIZE.decrementAndGet();
            }
        }
    }

    /** Returns the current number of cached resolutions (test seam). */
    static int cachedResolutionCountForTests() {
        return RESOLUTIONS.size();
    }

    /** Returns the configured maximum number of cached resolutions (test seam). */
    static int maxCachedResolutionsForTests() {
        return MAX_CACHED_RESOLUTIONS;
    }

    /** Clears cached resolutions for deterministic unit tests (test seam). */
    static void clearResolutionsForTests() {
        RESOLUTIONS.clear();
        RESOLUTION_ORDER.clear();
        RESOLUTION_SIZE.set(0);
    }

    // Identity-probe seam permits deterministic replacement-during-inspection tests.
    static <T> Resolution<T> resolve(
            final Path artifact,
            final List<Candidate<T>> candidates,
            final Function<Path, HostIdentityProbe> identityProbe) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            return new Refused<>("no reviewed contract candidates exist");
        }
        final HostIdentityProbe probe = identityProbe.apply(artifact);
        if (!probe.declared()) {
            return new Refused<>("host identity rejected: " + probe.status() + " — " + probe.detail());
        }
        final CubismHostIdentity identity = probe.identity().orElseThrow();
        final boolean declaredRelease = ReviewedCubismReleases.isReviewed(identity.version(), identity.build());
        try {
            final Resolution<T> resolution;
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
                final JarFile jar = handle.jar();
                if (declaredRelease) {
                    final String declared = identity.version();
                    final List<Candidate<T>> own = new ArrayList<>();
                    for (final Candidate<T> candidate : candidates) {
                        if (candidate.version().equals(declared)) {
                            own.add(candidate);
                        }
                    }
                    if (own.isEmpty()) {
                        return new Refused<>("no reviewed target contract for declared release " + declared);
                    }
                    // A reviewed release must prove its own contract, without borrowing
                    // one from another generation when its targets differ or are absent.
                    resolution = bindDeclared(jar, probe, own, true);
                } else {
                    resolution = bindStructurally(jar, probe, candidates, false);
                }
            }
            if (resolution instanceof Bound<T>
                    && !identity.artifact().equals(HostArtifactDigestCache.verifyCached(artifact))) {
                return new Refused<>("host artifact changed during contract inspection");
            }
            return resolution;
        } catch (IOException | RuntimeException failure) {
            return new Refused<>("host artifact could not be inspected: " + failure);
        }
    }

    private static <T> Resolution<T> bindDeclared(
            final JarFile jar,
            final HostIdentityProbe probe,
            final List<Candidate<T>> own,
            final boolean declaredRelease) {
        final List<Candidate<T>> matched = new ArrayList<>();
        final List<String> mismatch = new ArrayList<>();
        for (final Candidate<T> candidate : own) {
            final String missing = firstMissingTarget(jar, candidate.targetClasses());
            final String failed = missing != null ? missing : firstContractMismatch(jar, candidate);
            if (failed == null) {
                matched.add(candidate);
            } else {
                mismatch.add(candidate.version() + ":" + failed);
            }
        }
        if (matched.size() == 1) {
            final Candidate<T> candidate = matched.get(0);
            return new Bound<>(
                    candidate.version(), candidate.contract(), probe, List.of(candidate.version()), declaredRelease);
        }
        if (matched.isEmpty()) {
            return new Refused<>(
                    "declared reviewed release but the target contract is altered: " + String.join(", ", mismatch));
        }
        return new Refused<>("ambiguous reviewed contract binding: " + matched);
    }

    private static <T> Resolution<T> bindStructurally(
            final JarFile jar,
            final HostIdentityProbe probe,
            final List<Candidate<T>> candidates,
            final boolean declaredRelease) {
        final List<Candidate<T>> matched = new ArrayList<>();
        final List<String> mismatch = new ArrayList<>();
        for (final Candidate<T> candidate : candidates) {
            final String missing = firstMissingTarget(jar, candidate.targetClasses());
            if (missing != null) {
                mismatch.add(candidate.version() + ":" + missing);
                continue;
            }
            // An unreviewed declaration must prove both declared method signatures and method shapes,
            // refusing renamed obfuscation collisions or changed hook bodies per hook.
            final String contractFailed = firstContractMismatch(jar, candidate);
            if (contractFailed == null) {
                matched.add(candidate);
            } else {
                mismatch.add(candidate.version() + ":" + contractFailed);
            }
        }
        // Candidates that name different target sets cannot merge; behaviorally equivalent
        // contracts behind equal target sets describe one bound feature, so they merge.
        final List<Candidate<T>> distinct = new ArrayList<>();
        for (final Candidate<T> candidate : matched) {
            final Set<String> candidateSet = Set.copyOf(candidate.targetClasses());
            final boolean duplicate = distinct.stream()
                    .anyMatch(other -> sameContract(other.contract(), candidate.contract())
                            && Set.copyOf(other.targetClasses()).equals(candidateSet));
            if (!duplicate) {
                distinct.add(candidate);
            }
        }
        if (distinct.isEmpty()) {
            return new Refused<>("no reviewed target contract matched the host classes"
                    + (mismatch.isEmpty() ? "" : ": " + String.join(", ", mismatch)));
        }
        if (distinct.size() > 1) {
            return new Refused<>("ambiguous target contract: classes match reviewed generations " + versions(distinct));
        }
        // Every match here is the same contract under equivalent evidence; prefer the
        // candidate whose version the host declared, if any.
        final Candidate<T> bound = preferred(matched, probe);
        return new Bound<>(
                bound.version(),
                bound.contract(),
                probe,
                matched.stream().map(Candidate::version).toList(),
                declaredRelease);
    }

    private static <T> Candidate<T> preferred(final List<Candidate<T>> matched, final HostIdentityProbe probe) {
        final String declared =
                probe.identity().map(CubismHostIdentity::version).orElse(null);
        if (declared != null) {
            for (final Candidate<T> candidate : matched) {
                if (candidate.version().equals(declared)) {
                    return candidate;
                }
            }
            // An unreviewed patch on the same minor line is represented by its
            // reviewed sibling rather than an arbitrary older generation.
            for (final Candidate<T> candidate : matched) {
                if (sameMinorLine(candidate.version(), declared)) {
                    return candidate;
                }
            }
        }
        return matched.get(0);
    }

    private static boolean sameMinorLine(final String left, final String right) {
        return minorLine(left).equals(minorLine(right));
    }

    private static String minorLine(final String version) {
        final int first = version.indexOf('.');
        if (first < 0) return version;
        final int second = version.indexOf('.', first + 1);
        return second < 0 ? version : version.substring(0, second);
    }

    private static String versions(final List<? extends Candidate<?>> matched) {
        return matched.stream()
                .map(Candidate::version)
                .distinct()
                .sorted()
                .toList()
                .toString();
    }

    /**
     * Verifies that a class presented to a transformer belongs to the bound hook's contract.
     *
     * <p>An empty declaration means the caller established admission by another route — an
     * isolated bytecode fixture or a hook that scopes owners itself — so it never narrows.</p>
     *
     * @param targets internal names of the bound contract's target classes
     * @param owner internal class name supplied by the defining loader
     * @return whether this owner is one the reviewed contract names, or the contract names none
     */
    public static boolean declaresTarget(final Set<String> targets, final String owner) {
        return targets.isEmpty() || (owner != null && targets.contains(owner));
    }

    /**
     * The first declared target class the artifact lacks, or {@code null} when every entry exists.
     */
    private static String firstMissingTarget(final JarFile jar, final List<String> targets) {
        for (final String owner : targets) {
            try {
                if (!ArtifactJarSession.hasClassEntry(jar, owner + ".class")) {
                    return owner + " absent";
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return null;
    }

    /**
     * Checks candidate equivalence, delegating to {@link EquivalentContract} when present so builds
     * with distinct metadata but identical selectors collapse cleanly.
     */
    private static <T> boolean sameContract(final T left, final T right) {
        if (left instanceof EquivalentContract<?> equivalent && right != null && left.getClass() == right.getClass()) {
            // left.getClass() == right.getClass() guarantees matching EquivalentContract<T> type.
            @SuppressWarnings("unchecked")
            final EquivalentContract<T> typed = (EquivalentContract<T>) equivalent;
            return typed.sameContract(right);
        }
        return Objects.equals(left, right);
    }

    /** Verifies required method declarations and reviewed method shapes before binding. */
    private static String firstContractMismatch(final JarFile jar, final Candidate<?> candidate) {
        final String requiredFailed = firstMissingRequiredMethod(jar, candidate.requiredMethods());
        if (requiredFailed != null) {
            return requiredFailed;
        }
        return firstMethodShapeMismatch(jar, candidate);
    }

    private static String firstMissingRequiredMethod(
            final JarFile jar, final List<MethodSignatureSpec> requiredMethods) {
        if (requiredMethods.isEmpty()) {
            return null;
        }
        final Map<String, List<MethodSignatureSpec>> byOwner = new LinkedHashMap<>();
        for (final MethodSignatureSpec required : requiredMethods) {
            byOwner.computeIfAbsent(required.owner(), ignored -> new ArrayList<>())
                    .add(required);
        }
        final Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache = ArtifactJarSession.metadataCache(jar);
        for (final Map.Entry<String, List<MethodSignatureSpec>> entry : byOwner.entrySet()) {
            final String owner = entry.getKey();
            final List<MethodSignatureSpec> ownerMethods = entry.getValue();
            final StaticSelectorVerifier.ClassMetadata metadata;
            try {
                metadata = metadataCache.computeIfAbsent(owner, key -> {
                    final byte[] bytes = readClassEntry(jar, key);
                    if (bytes == null) {
                        return null;
                    }
                    try {
                        final StaticSelectorVerifier.ClassMetadata parsed =
                                StaticSelectorVerifier.parseClassMetadata(bytes);
                        if (!key.equals(parsed.internalName())) {
                            throw new OwnerMismatchException();
                        }
                        return parsed;
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                });
            } catch (OwnerMismatchException mismatch) {
                final MethodSignatureSpec first = ownerMethods.get(0);
                return first.owner() + "#" + first.method() + first.descriptor() + " absent";
            } catch (RuntimeException failure) {
                return owner + " method contract unreadable";
            }
            if (metadata == null) {
                return owner + " method contract unreadable";
            }
            for (final MethodSignatureSpec required : ownerMethods) {
                if (!declaresMethod(metadata, required.method(), required.descriptor())) {
                    return required.owner() + "#" + required.method() + required.descriptor() + " absent";
                }
            }
        }
        return null;
    }

    private static boolean declaresMethod(
            final StaticSelectorVerifier.ClassMetadata metadata, final String method, final String descriptor) {
        final List<StaticSelectorVerifier.MemberMetadata> declared =
                metadata.methodsByName().get(method);
        if (declared == null) {
            return false;
        }
        for (final StaticSelectorVerifier.MemberMetadata candidate : declared) {
            if (descriptor.equals(candidate.descriptor())) {
                return true;
            }
        }
        return false;
    }

    private static final class OwnerMismatchException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    /**
     * Verifies the candidate's reviewed method shapes. Every declared shape must match, so an
     * unreviewed build is admitted only when the exact bodies the hook rewrites are identical.
     * A candidate that declares no shape binds on its target classes alone.
     */
    static String firstMethodShapeMismatch(final JarFile jar, final Candidate<?> candidate) {
        final List<MethodShapeSpec> shapes = candidate.methodShapes();
        if (shapes.isEmpty()) {
            return null;
        }
        final Map<String, List<MethodShapeSpec>> byOwner = new LinkedHashMap<>();
        for (final MethodShapeSpec shape : shapes) {
            byOwner.computeIfAbsent(shape.owner(), ignored -> new ArrayList<>()).add(shape);
        }
        for (final Map.Entry<String, List<MethodShapeSpec>> entry : byOwner.entrySet()) {
            final String owner = entry.getKey();
            final byte[] bytes = readClassEntry(jar, owner);
            if (bytes == null) {
                return owner + " method shape unreadable";
            }
            final ReviewedMethodShape.ClassShapes classShapes;
            try {
                classShapes = ReviewedMethodShape.inspectClass(bytes, owner);
            } catch (RuntimeException failure) {
                return owner + " method shape unreadable";
            }
            for (final MethodShapeSpec shape : entry.getValue()) {
                final List<String> observed = classShapes.read(shape.method(), shape.descriptor());
                if (!shape.matches(observed)) {
                    return shape.owner() + "#" + shape.method() + shape.descriptor() + " shape mismatch";
                }
            }
        }
        return null;
    }

    private static byte[] readClassEntry(final JarFile jar, final String owner) {
        try {
            return ArtifactJarSession.readClassBytesReadOnly(jar, owner + ".class");
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }
}
