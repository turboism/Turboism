package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.export.ExportSettingsHookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.compat.HostIdentityProbe;
import dev.turboism.mapping.verification.contract.CubismHostIdentity;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.SliceContract;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Covers the export-settings admission gate in {@link ExportSettingsHookContributor}. */
final class TurboismAgentExportSettingsAdmissionTest {

    private static final String VERSION_5_3_02 = "5.3.02";
    private static final String VERSION_5_3_03 = "5.3.03";
    private static final int BUILD_5_3_02 = 503020001;
    private static final String EDITOR_MODEL_SLICE = "editor-model";

    @Test
    void exportSettingsFollowOrdinaryReviewedAdmission() {
        final ExportSettingsHookContributor contributor = new ExportSettingsHookContributor();
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.0.00", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.0.06", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.2.03", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved(VERSION_5_3_02, true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved(VERSION_5_3_03, true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.0.00", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.0.06", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved(VERSION_5_3_02, false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.2.03", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved(VERSION_5_3_03, false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3.02.1", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.4.00", true)));
    }

    @Test
    void exportSettingsAdmitsDeclaredGenerationCompatibleHostWhenSliceAdmitted() {
        final ExportSettingsHookContributor contributor = new ExportSettingsHookContributor();
        assertTrue(contributor.admitted(compatibleEnvironment(VERSION_5_3_02, VERSION_5_3_02, true)));
        assertFalse(contributor.admitted(compatibleEnvironment(VERSION_5_3_02, VERSION_5_3_02, false)));
        assertFalse(contributor.admitted(compatibleEnvironment(VERSION_5_3_02, VERSION_5_3_03, true)));
    }

    @Test
    void aHostWithoutResolutionNeverReachesTheHook() {
        final ExportSettingsHookContributor contributor = new ExportSettingsHookContributor();
        assertFalse(contributor.admitted(HookEnvironments.admitted(VERSION_5_3_03, true)));
    }

    private static HookEnvironment compatibleEnvironment(
            final String declaredVersion, final String editorSourceVersion, final boolean includeProtectedExport) {
        final HostArtifactDigest artifact = new HostArtifactDigest(1, "b".repeat(64));
        final CubismHostIdentity identity = new CubismHostIdentity(
                "Live2D Cubism Editor",
                declaredVersion,
                Optional.empty(),
                BUILD_5_3_02,
                "com/live2d/cubism/h",
                artifact);
        final Map<String, CompatibilityResolution.SliceResolution> slices = new LinkedHashMap<>();
        slices.put(EDITOR_MODEL_SLICE, compatibleSlice(EDITOR_MODEL_SLICE, editorSourceVersion, identity));
        if (includeProtectedExport) {
            slices.put(
                    ProtectedExportChooserProfile.ADAPTER_SLICE_ID,
                    compatibleSlice(ProtectedExportChooserProfile.ADAPTER_SLICE_ID, declaredVersion, identity));
        }
        final CompatibilityResolution resolution = CompatibilityResolution.of(
                CompatibilityResolution.Mode.COMPATIBLE,
                new HostIdentityProbe(HostIdentityProbe.Status.DECLARED, Optional.of(identity), "fixture"),
                slices,
                true,
                "fixture");
        return HookEnvironment.builder()
                .profile(declaredVersion)
                .fullRuntimeAdmission(false)
                .hostResolution(resolution)
                .build();
    }

    private static CompatibilityResolution.SliceResolution compatibleSlice(
            final String sliceId, final String sourceVersion, final CubismHostIdentity identity) {
        return new CompatibilityResolution.SliceResolution(
                sliceId,
                CompatibilityResolution.SliceStatus.ADMITTED,
                Optional.of(new SliceContract(
                        sliceId,
                        sourceVersion,
                        "cubism-" + sourceVersion + "-" + sliceId + ".json",
                        "fixture-verification",
                        "fixture-adapter",
                        identity.version(),
                        identity.build(),
                        identity.artifact(),
                        true,
                        Set.of(ProtectedExportChooserProfile.CAPABILITY_ID),
                        Map.of())),
                List.of(sourceVersion),
                "fixture");
    }
}
