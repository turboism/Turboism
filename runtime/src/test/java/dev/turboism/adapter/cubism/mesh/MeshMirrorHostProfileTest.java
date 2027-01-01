package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeshMirrorHostProfileTest {

    @Test
    void exact5303UsesTheReviewedNative53TupleWithoutBackports() {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_03)
                .orElseThrow();

        assertEquals(MeshMirrorHostProfile.reviewed52And53(), profile);
        assertNull(profile.toolEligibility());
        assertNull(profile.selectedPointMove());
        assertNull(profile.linkedDeletion());
    }

    @Test
    void exact5051UsesTheReviewed52TupleWithTheLegacyAxisDrawAndBackports() {
        for (final String version : List.of("5.0.00", "5.0.06", "5.1.00", "5.1.03")) {
            final MeshMirrorHostProfile profile =
                    MeshMirrorHostProfile.forReviewedVersion(version).orElseThrow();
            assertNull(profile.mirrorAxisDrawOwner(), version);
            assertNull(profile.mirrorAxisDrawMethod(), version);
            assertNull(profile.mirrorAxisDrawDescriptor(), version);
            assertEquals("C", profile.legacyAxisDraw().enclosingMethod(), version);
            assertEquals("()V", profile.legacyAxisDraw().enclosingDescriptor(), version);
            assertEquals(
                    version.startsWith("5.0.")
                            ? "com/live2d/cubism/view/context/J"
                            : "com/live2d/cubism/view/context/K",
                    profile.legacyAxisDraw().enclosingOwner(),
                    version);
            assertEquals(0, profile.legacyAxisDraw().callOrdinal(), version);
            assertNotNull(profile.toolEligibility(), version);
            assertNotNull(profile.selectedPointMove(), version);
            assertNotNull(profile.linkedDeletion(), version);
        }
    }

    /**
     * Pins the guide context and the two weave decisions of every reviewed release.
     *
     * <p>javap on every reviewed jar shows {@code context/J} carrying {@code C()V} on 5.0.x only,
     * {@code context/K} from 5.1.00 on, the dedicated {@code a(F,Z,F,CColor)V} axis draw from
     * 5.2.00 on, and native mirror-linked deletion from 5.3.00 on.</p>
     */
    @Test
    void everyReviewedReleaseResolvesItsReviewedGuideGeneration() {
        int resolved = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final MeshMirrorHostProfile profile =
                    MeshMirrorHostProfile.forReviewedVersion(version).orElseThrow();
            final String guide = version.compareTo("5.1.00") < 0
                    ? "com/live2d/cubism/view/context/J"
                    : "com/live2d/cubism/view/context/K";
            final boolean legacyAxisDraw = version.compareTo("5.2.00") < 0;
            final boolean backport = version.compareTo("5.3.00") < 0;

            if (legacyAxisDraw) {
                assertEquals(guide, profile.legacyAxisDraw().enclosingOwner(), version);
                assertNull(profile.mirrorAxisDrawOwner(), version);
            } else {
                assertNull(profile.legacyAxisDraw(), version);
                assertEquals(guide, profile.mirrorAxisDrawOwner(), version);
            }
            assertEquals(backport, profile.linkedDeletion() != null, version);
            assertEquals(backport, profile.toolEligibility() != null, version);
            assertEquals(backport, profile.selectedPointMove() != null, version);
            resolved++;
        }
        assertTrue(resolved > 0, "no reviewed Cubism version carried a guide generation");
    }

    @Test
    void unknownArtifactsRemainRejected() {
        assertTrue(MeshMirrorHostProfile.forArtifact(new HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
    }
}
