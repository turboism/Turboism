package dev.turboism.mapping.verification.contract;

import java.util.List;
import java.util.Objects;

/**
 * Structural-verification outcome for an artifact whose whole-file digest is
 * deliberately not pinned: only the declared selector tuples are checked.
 *
 * @param artifact measured size/SHA-256 of the artifact actually examined
 * @param results one result per requested selector, in request order
 */
public record StructureVerificationReport(HostArtifactDigest artifact, List<StaticSelectorResult> results) {

    /**
     * Creates a new {@code StructureVerificationReport} instance.
     *
     * @param artifact the artifact
     * @param results the results
     */
    public StructureVerificationReport {
        artifact = Objects.requireNonNull(artifact, "artifact");
        results = List.copyOf(Objects.requireNonNull(results, "results"));
    }

    /**
     * Returns whether every requested selector verified statically.
     *
     * @return {@code true} when results are non-empty and all verified statically
     */
    public boolean allVerified() {
        return !results.isEmpty()
                && results.stream().allMatch(result -> result.status() == StaticVerificationStatus.VERIFIED_STATIC);
    }
}
