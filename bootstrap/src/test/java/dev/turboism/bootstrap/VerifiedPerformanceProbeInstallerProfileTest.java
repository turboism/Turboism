package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.performance.PerformanceProbeTargets;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.bootstrap.installer.probe.VerifiedPerformanceProbeInstaller;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class VerifiedPerformanceProbeInstallerProfileTest {

    @Test
    void exact5302And5303ArtifactsSelectIndependentProfiles() {
        final VerifiedPerformanceProbeInstaller.ProbeProfile cubism5302 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02);
        final VerifiedPerformanceProbeInstaller.ProbeProfile cubism5303 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_03);

        assertEquals("5.3.02", cubism5302.cubismVersion());
        assertEquals(7, cubism5302.targets().size());
        assertEquals("5.3.03", cubism5303.cubismVersion());
        assertEquals(7, cubism5303.targets().size());
        assertEquals(cubism5302.targets(), cubism5303.targets());
    }

    @Test
    void imagePipelineIsOptInAndOnlyAdmittedOnReviewed53x() {
        final var profile =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02, "images");
        assertEquals(12, profile.targets().size());
        org.junit.jupiter.api.Assertions.assertTrue(profile.targets().stream()
                .anyMatch(target -> target.descriptor()
                        .equals("(Ljava/io/InputStream;Lcom/live2d/graphics/n;)Lcom/live2d/graphics/CWritableImage;")));
        assertEquals(
                7,
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02, "camera")
                        .targets()
                        .size());
        assertEquals(
                profile.targets(),
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_03, "images")
                        .targets());
        assertEquals(
                profile.targets(),
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_04, "images")
                        .targets());
        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedPerformanceProbeInstaller.profileForArtifact(
                        ReviewedHostArtifacts.CUBISM_5_2_03, "images"));
        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedPerformanceProbeInstaller.profileForArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02, "unknown"));
    }

    @Test
    void everyOtherArtifactRemainsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedPerformanceProbeInstaller.profileForArtifact(new HostArtifactDigest(1L, "0".repeat(64))));
    }

    @Test
    void everyReviewedReleaseKeepsItsTargetFamily() {
        final Map<String, List<String>> owners = TargetClassTable.load("performance-probe");
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            if (!VerifiedPerformanceProbeInstaller.probeSupported(version)) {
                assertThrows(
                        IllegalArgumentException.class,
                        () -> VerifiedPerformanceProbeInstaller.profileForArtifact(artifact),
                        version);
                continue;
            }
            final var profile = VerifiedPerformanceProbeInstaller.profileForArtifact(artifact);
            assertEquals(version, profile.cubismVersion(), version);
            assertEquals(PerformanceProbeTargets.targetsFor(version, false), profile.targets(), version);
            assertEquals(
                    12,
                    VerifiedPerformanceProbeInstaller.profileForArtifact(artifact, "images")
                            .targets()
                            .size(),
                    version);
            for (final var target : profile.targets()) {
                assertTrue(
                        owners.get(version).contains(target.ownerInternalName()),
                        version + " declares " + target.ownerInternalName());
            }
        }
    }

    @Test
    void memoryAndWorkflowsProfilesResolveSafelyAcrossReviewedVersions() {
        final var workflows5302 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02, "workflows");
        assertEquals(11, workflows5302.targets().size());

        final var workflows5203 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_2_03, "workflows");
        assertEquals(5, workflows5203.targets().size());

        final var memory5203 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_2_03, "memory");
        assertEquals(1, memory5203.targets().size());

        final var startup5302 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_3_02, "startup");
        assertEquals(7, startup5302.targets().size());

        final var startup5203 =
                VerifiedPerformanceProbeInstaller.profileForArtifact(ReviewedHostArtifacts.CUBISM_5_2_03, "startup");
        assertEquals(1, startup5203.targets().size());
    }
}
