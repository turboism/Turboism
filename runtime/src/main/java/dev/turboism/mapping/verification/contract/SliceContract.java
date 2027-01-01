package dev.turboism.mapping.verification.contract;

import dev.turboism.compatibility.policy.ReviewedCubismReleases;
import dev.turboism.internal.Requirements;
import java.util.Objects;
import java.util.Set;

/**
 * The binding decided for one adapter slice: which reviewed contract the host
 * artifact was admitted under, and whether that admission is exact
 * (byte-identical reviewed artifact) or compatibility (structural selector
 * match against an unreviewed build).
 *
 * @param sliceId stable slice key such as {@code "editor-model"}
 * @param sourceVersion the reviewed Cubism version the bound record was authored against
 * @param recordFileName embedded verification record resource name under
 *     {@code META-INF/turboism/verification/}
 * @param verificationId the bound record's stable verification identity
 * @param adapterSliceId the bound record's adapter-slice identity
 * @param declaredVersion the version the host itself declared at probe time
 * @param declaredBuild the build the host itself declared at probe time
 * @param probedArtifact measured identity of this slice's artifact when its contract was checked
 * @param compatible {@code true} when the host artifact is unreviewed and the
 *     slice was admitted structurally; {@code false} for exact reviewed
 *     bindings
 * @param capabilities the capability ids actually admitted under this binding:
 *     the bound record's declared {@code capabilityIds}, minus any ids whose
 *     record-declared {@code capabilityConditions} (structure, declared
 *     generation, named hook contract) were not satisfied by this binding
 * @param droppedCapabilities the capability ids this binding refused, paired
 *     with the unsatisfied condition that dropped them
 */
public record SliceContract(
        String sliceId,
        String sourceVersion,
        String recordFileName,
        String verificationId,
        String adapterSliceId,
        String declaredVersion,
        int declaredBuild,
        HostArtifactDigest probedArtifact,
        boolean compatible,
        Set<String> capabilities,
        java.util.Map<String, String> droppedCapabilities) {
    /**
     * Creates a new {@code SliceContract} instance.
     *
     * @param sliceId the slice id
     * @param sourceVersion the source version
     * @param recordFileName the record file name
     * @param verificationId the verification id
     * @param adapterSliceId the adapter slice id
     * @param declaredVersion the declared version
     * @param declaredBuild the declared build
     * @param probedArtifact the probed artifact
     * @param compatible whether compatible is enabled
     * @param capabilities the capabilities
     * @param droppedCapabilities the dropped capabilities
     */
    public SliceContract {
        sliceId = Requirements.text(sliceId, "sliceId");
        sourceVersion = Requirements.text(sourceVersion, "sourceVersion");
        recordFileName = Requirements.text(recordFileName, "recordFileName");
        verificationId = Requirements.text(verificationId, "verificationId");
        adapterSliceId = Requirements.text(adapterSliceId, "adapterSliceId");
        declaredVersion = Requirements.text(declaredVersion, "declaredVersion");
        if (declaredBuild <= 0) {
            throw new IllegalArgumentException("declaredBuild must be positive");
        }
        probedArtifact = Objects.requireNonNull(probedArtifact, "probedArtifact");
        capabilities = Set.copyOf(Objects.requireNonNull(capabilities, "capabilities"));
        droppedCapabilities = java.util.Map.copyOf(Objects.requireNonNull(droppedCapabilities, "droppedCapabilities"));
    }

    /**
     * Whether this compatibility binding landed on the host's own declared
     * generation: the declared version/build is a reviewed release and
     * this slice's contract verified against that generation's record.
     * Declared-bound slices may host runtime hooks and transaction bridges;
     * slices bound to another generation carry structural evidence only.
     *
     * @return {@code true} only for a compatible slice bound to the declared
     *     reviewed generation
     */
    public boolean declaredGenerationBound() {
        return compatible
                && sourceVersion.equals(declaredVersion)
                && ReviewedCubismReleases.isReviewed(declaredVersion, declaredBuild)
                && ReviewedHostArtifacts.admitsFullRuntime(declaredVersion);
    }
}
