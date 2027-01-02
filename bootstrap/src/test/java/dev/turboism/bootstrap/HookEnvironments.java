package dev.turboism.bootstrap;

import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.CubismHostIdentity;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.SliceContract;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Admission environments for hook contributor tests.
 *
 * <p>{@link HookEnvironment} is package-private, so this helper lives beside the production type.
 * It states only the admission facts a contributor may read: the host profile, whether the agent
 * granted full runtime admission, and the slice contracts the reviewed tables cover.</p>
 */
final class HookEnvironments {

    /** Host profile the reviewed Cubism build reports when a test does not pin one. */
    static final String REVIEWED_PROFILE = "5.3.03";

    private static final String PROJECT_WORKSPACE_SLICE = "project-workspace";
    private static final String EDITOR_MODEL_SLICE = "editor-model";
    private static final String CONTROL_APPEARANCE_SLICE = "ui-control-appearance";

    /** Declared build number for a profile that names no reviewed release. */
    private static final int FIXTURE_BUILD = 1;

    private HookEnvironments() {}

    /** Returns an environment for the reviewed host profile. */
    static HookEnvironment admitted(final boolean admitted) {
        return admitted(REVIEWED_PROFILE, admitted);
    }

    /** Returns an environment with an explicit host profile and admission verdict. */
    static HookEnvironment admitted(final String profile, final boolean admitted) {
        return HookEnvironment.builder()
                .profile(profile)
                .fullRuntimeAdmission(admitted)
                .build();
    }

    /**
     * Returns an environment whose host resolution admits the slices the reviewed tables
     * cover for {@code profile}. Use it for a contributor that reads slice admission.
     */
    static HookEnvironment resolved(final String profile, final boolean admitted) {
        return HookEnvironment.builder()
                .profile(profile)
                .fullRuntimeAdmission(admitted)
                .hostResolution(resolution(profile, admitted))
                .build();
    }

    private static CompatibilityResolution resolution(final String profile, final boolean admitted) {
        final CubismHostIdentity identity = new CubismHostIdentity(
                "Live2D Cubism",
                profile,
                Optional.empty(),
                buildOf(profile),
                "com/live2d/cubism/h",
                new HostArtifactDigest(1, "a".repeat(64)));
        final Map<String, CompatibilityResolution.SliceResolution> slices = new LinkedHashMap<>();
        addSlice(slices, PROJECT_WORKSPACE_SLICE, profile, identity);
        addSlice(slices, EDITOR_MODEL_SLICE, profile, identity);
        if (isReviewed(profile)) {
            addSlice(slices, CONTROL_APPEARANCE_SLICE, profile, identity);
        }
        if (ProtectedExportChooserProfile.supportsHostVersion(profile)) {
            addSlice(slices, ProtectedExportChooserProfile.ADAPTER_SLICE_ID, profile, identity);
        }
        return CompatibilityResolution.of(
                CompatibilityResolution.Mode.VERIFIED,
                new HostIdentityProbe(HostIdentityProbe.Status.DECLARED, Optional.of(identity), "fixture"),
                slices,
                admitted,
                "fixture");
    }

    private static void addSlice(
            final Map<String, CompatibilityResolution.SliceResolution> slices,
            final String sliceId,
            final String profile,
            final CubismHostIdentity identity) {
        slices.put(
                sliceId,
                new CompatibilityResolution.SliceResolution(
                        sliceId,
                        CompatibilityResolution.SliceStatus.ADMITTED,
                        Optional.of(new SliceContract(
                                sliceId,
                                profile,
                                "cubism-" + profile + "-" + sliceId + ".json",
                                "fixture-verification",
                                "fixture-adapter",
                                profile,
                                identity.build(),
                                identity.artifact(),
                                false,
                                Set.of(),
                                Map.of())),
                        List.of(profile),
                        "fixture"));
    }

    private static boolean isReviewed(final String profile) {
        return profile != null && ReviewedHostArtifacts.reviewedCubismVersions().contains(profile);
    }

    private static int buildOf(final String profile) {
        return ReviewedReleaseTable.find(profile)
                .map(ReviewedReleaseTable.Release::build)
                .orElse(FIXTURE_BUILD);
    }
}
