package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.HostArtifactFingerprint;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StructureVerificationReport;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.jar.HostClassSourceAttestor;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import dev.turboism.mapping.verification.resolver.VerifiedAccessPlan;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

/** Shared construction workflow for runtime-owned manifests and verified host bytes. */
final class PinnedVerifiedResolverWorkflow {

    /** Resolver builds slower than this are named at INFO; a routine build stays at DEBUG. */
    private static final long SLOW_RESOLVER_MILLIS = 50L;

    private final StaticVerificationRecordLoader loader = new StaticVerificationRecordLoader();
    private final StaticSelectorVerifier verifier = new StaticSelectorVerifier();
    private final HostClassSourceAttestor attestor = new HostClassSourceAttestor();

    VerifiedMemberResolver create(
            final Path reviewedRecord,
            final Path verifiedArtifact,
            final ClassLoader hostClassLoader,
            final Manifest manifest)
            throws IOException {
        return create(reviewedRecord, verifiedArtifact, hostClassLoader, manifest, null);
    }

    VerifiedMemberResolver create(
            final Path reviewedRecord,
            final Path verifiedArtifact,
            final ClassLoader hostClassLoader,
            final Manifest manifest,
            final RuntimeScope runtimeScope)
            throws IOException {
        Objects.requireNonNull(reviewedRecord, "reviewedRecord");
        Objects.requireNonNull(verifiedArtifact, "verifiedArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(manifest, "manifest");

        // Resolver construction is one opaque block of host admission; each stage is reported so a
        // slow launch names the stage instead of the whole call.
        final StringBuilder timeline = new StringBuilder();
        final long[] mark = {System.nanoTime()};
        final long startedAt = mark[0];
        final StaticVerificationRecord record = requireReviewedRecord(reviewedRecord, manifest);
        recordStep(timeline, mark, "record");
        final HostArtifactDigest before = HostArtifactDigestCache.cached(verifiedArtifact);
        if (before.size() != manifest.artifactSize() || !before.sha256().equals(manifest.artifactSha256())) {
            throw new IllegalArgumentException("host artifact is not the reviewed Cubism artifact");
        }
        final StaticVerificationReport report =
                verifier.verify(verifiedArtifact, record.artifact(), record.selectors());
        recordStep(timeline, mark, "verify");
        final VerifiedAccessPlan verifiedPlan = VerifiedAccessPlan.from(record, report);
        recordStep(timeline, mark, "plan");
        final boolean manifestMatches = runtimeScope == null
                ? verifiedPlan.authorizes(
                        manifest.adapterSliceId(), manifest.capabilityIds(), manifest.requiredAliases())
                : verifiedPlan.authorizesFeatureSet(
                        manifest.adapterSliceId(), manifest.capabilityIds(), manifest.requiredAliases());
        if (!manifestMatches) {
            throw new IllegalArgumentException("record selectors do not match the runtime-owned manifest");
        }
        attestor.attest(verifiedArtifact, hostClassLoader, verifiedPlan.selectors());
        recordStep(timeline, mark, "attest");
        final HostArtifactDigest after = HostArtifactDigestCache.verifyCached(verifiedArtifact);
        if (!after.equals(before)) {
            throw new IllegalArgumentException("verified artifact changed during runtime attestation");
        }
        final VerifiedAccessPlan accessPlan = runtimeScope == null
                ? verifiedPlan
                : verifiedPlan.restrictTo(runtimeScope.capabilityIds(), runtimeScope.requiredAliases());
        recordStep(timeline, mark, "tail");
        final long totalMillis = (System.nanoTime() - startedAt) / 1_000_000L;
        final String message = "Host resolver timeline:" + timeline + " totalMs=" + totalMillis;
        if (totalMillis >= SLOW_RESOLVER_MILLIS) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info("host-bind", message);
        } else {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug("host-bind", message);
        }
        return new VerifiedMemberResolver(accessPlan, hostClassLoader);
    }

    private static void recordStep(final StringBuilder timeline, final long[] mark, final String step) {
        final long now = System.nanoTime();
        timeline.append(' ').append(step).append('=').append((now - mark[0]) / 1_000_000L);
        mark[0] = now;
    }

    /**
     * Builds a resolver under a compatibility {@link SliceContract}: every exposed
     * selector must still verify statically, but the artifact digest is measured
     * rather than matched to a reviewed fingerprint. Classloader/CodeSource
     * attestation and the unchanged-artifact post-check are identical to the exact
     * path.
     */
    VerifiedMemberResolver createCompatible(
            final Path reviewedRecord,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final SliceContract contract)
            throws IOException {
        Objects.requireNonNull(reviewedRecord, "reviewedRecord");
        Objects.requireNonNull(hostArtifact, "hostArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(contract, "contract");
        if (!contract.compatible()) {
            throw new IllegalArgumentException("compatibility resolver requires a compatible contract");
        }
        final StaticVerificationRecord record = loader.load(reviewedRecord).record();
        if (!record.verificationId().equals(contract.verificationId())
                || !record.adapterSliceId().equals(contract.adapterSliceId())
                || !record.cubismVersion().equals(contract.sourceVersion())) {
            throw new IllegalArgumentException("verification record does not match the admitted contract");
        }
        final HostArtifactDigest before = HostArtifactDigestCache.cached(hostArtifact);
        if (!before.equals(contract.probedArtifact())) {
            throw new IllegalArgumentException("host artifact changed since compatibility probing");
        }
        final StructureVerificationReport report = verifier.verifyStructure(hostArtifact, record.selectors());
        final VerifiedAccessPlan verifiedPlan = VerifiedAccessPlan.fromCompatibility(
                record,
                report,
                contract.declaredVersion(),
                new HostArtifactFingerprint(contract.declaredVersion(), before.size(), before.sha256()));
        attestor.attest(hostArtifact, hostClassLoader, verifiedPlan.selectors());
        final HostArtifactDigest after = HostArtifactDigestCache.verifyCached(hostArtifact);
        if (!after.equals(before)) {
            throw new IllegalArgumentException("admitted artifact changed during runtime attestation");
        }
        final VerifiedAccessPlan accessPlan = verifiedPlan.restrictTo(
                contract.capabilities(),
                verifiedPlan.selectors().stream()
                        .map(StaticSelector::alias)
                        .collect(java.util.stream.Collectors.toSet()));
        return new VerifiedMemberResolver(accessPlan, hostClassLoader);
    }

    /**
     * Loads a schema-valid record and checks its identity, capabilities and aliases
     * against the runtime manifest. Host bytes and selector structure are checked by
     * {@link #create} before constructing a resolver.
     */
    StaticVerificationRecord requireReviewedRecord(final Path reviewedRecord, final Manifest manifest)
            throws IOException {
        final StaticVerificationRecordLoader.LoadedRecord loaded = loader.load(reviewedRecord);
        final StaticVerificationRecord record = loaded.record();
        requireManifestRecord(record, manifest);
        return record;
    }

    private static void requireManifestRecord(final StaticVerificationRecord record, final Manifest manifest) {
        if (!record.verificationId().equals(manifest.verificationId())
                || !record.adapterSliceId().equals(manifest.adapterSliceId())
                || !record.cubismVersion().equals(manifest.cubismVersion())
                || !record.profileId().equals(manifest.profileId())
                || !Set.copyOf(record.capabilityIds()).equals(manifest.capabilityIds())
                || record.artifact().size() != manifest.artifactSize()
                || !record.artifact().sha256().equals(manifest.artifactSha256())) {
            throw new IllegalArgumentException("verification record fields do not match the reviewed manifest");
        }
    }

    record RuntimeScope(Set<String> capabilityIds, Set<String> requiredAliases) {
        RuntimeScope {
            capabilityIds = Set.copyOf(capabilityIds);
            requiredAliases = Set.copyOf(requiredAliases);
        }
    }

    record Manifest(
            String verificationId,
            String cubismVersion,
            String profileId,
            long artifactSize,
            String artifactSha256,
            String adapterSliceId,
            Set<String> capabilityIds,
            Set<String> requiredAliases) {
        Manifest {
            Objects.requireNonNull(verificationId, "verificationId");
            Objects.requireNonNull(cubismVersion, "cubismVersion");
            Objects.requireNonNull(profileId, "profileId");
            Objects.requireNonNull(artifactSha256, "artifactSha256");
            Objects.requireNonNull(adapterSliceId, "adapterSliceId");
            capabilityIds = Set.copyOf(capabilityIds);
            requiredAliases = Set.copyOf(requiredAliases);
        }
    }
}
