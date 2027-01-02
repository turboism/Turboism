package dev.turboism.adapter.cubism.optimization.startup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import org.junit.jupiter.api.Test;

class StartupSuppressionProfileTest {

    @Test
    void selectsIndependentExactProfilesForEveryReviewedCubismArtifact() {

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            assertTrue(
                    StartupSuppressionProfile.forArtifact(artifact).isPresent(),
                    () -> "no suppression profile for reviewed artifact " + artifact);
        }
    }

    @Test
    void selectsIndependentExactProfilesForBothReviewedCubismArtifacts() {
        final StartupSuppressionProfile cubism52 = StartupSuppressionProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_2_03)
                .orElseThrow();
        final StartupSuppressionProfile cubism53 = StartupSuppressionProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();

        assertEquals("5.2.03", cubism52.cubismVersion());
        assertEquals("()Lcom/live2d/ui/window/X;", cubism52.splashMethod().descriptor());
        assertEquals("5.3.02", cubism53.cubismVersion());
        assertEquals("()Lcom/live2d/ui/window/V;", cubism53.splashMethod().descriptor());
    }

    @Test
    void bindsTheLegacySplashFactoryAndAbsentInformationCallOnCubism50x() {
        final StartupSuppressionProfile cubism500 = StartupSuppressionProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_0_00)
                .orElseThrow();
        final StartupSuppressionProfile cubism503 = StartupSuppressionProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_0_03)
                .orElseThrow();
        final StartupSuppressionProfile cubism5103 = StartupSuppressionProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_1_03)
                .orElseThrow();

        assertEquals("c", cubism500.splashMethod().name());
        assertEquals("()Lcom/live2d/ui/window/Y;", cubism500.splashMethod().descriptor());
        assertTrue(cubism500.informationCall().isEmpty());
        assertEquals("e", cubism503.splashMethod().name());
        assertEquals("()Lcom/live2d/ui/window/X;", cubism503.splashMethod().descriptor());
        assertTrue(cubism503.informationCall().isEmpty());
        assertEquals("e", cubism5103.splashMethod().name());
        assertEquals("()Lcom/live2d/ui/window/X;", cubism5103.splashMethod().descriptor());
        assertTrue(cubism5103.informationCall().isPresent());
    }

    /**
     * Pins the splash-factory shape and the information call of every reviewed release.
     *
     * <p>javap on every reviewed jar places the splash factory at
     * {@code c()Lcom/live2d/ui/window/Y;} on 5.0.00–5.0.02, at
     * {@code e()Lcom/live2d/ui/window/X;} on 5.0.03–5.2.03 and at
     * {@code e()Lcom/live2d/ui/window/V;} from 5.3.00 on. {@code CEAppCtrl.showInformation()V}
     * exists from 5.1.00 on and is absent on every 5.0.x release.</p>
     */
    @Test
    void everyReviewedReleaseResolvesItsReviewedSuppressionShape() {
        int resolved = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final StartupSuppressionProfile profile = StartupSuppressionProfile.forArtifact(
                            ReviewedHostArtifacts.artifactOf(version).orElseThrow())
                    .orElseThrow();

            assertEquals(version, profile.cubismVersion());
            assertEquals(expectedSplashMethod(version), profile.splashMethod().name(), version);
            assertEquals(
                    expectedSplashDescriptor(version), profile.splashMethod().descriptor(), version);
            assertEquals(
                    version.compareTo("5.1.00") >= 0, profile.informationCall().isPresent(), version);
            resolved++;
        }
        assertTrue(resolved > 0, "no reviewed Cubism version carried a suppression shape");
    }

    private static String expectedSplashMethod(final String version) {
        return version.compareTo("5.0.03") < 0 ? "c" : "e";
    }

    private static String expectedSplashDescriptor(final String version) {
        if (version.compareTo("5.0.03") < 0) return "()Lcom/live2d/ui/window/Y;";
        return version.compareTo("5.3.00") < 0 ? "()Lcom/live2d/ui/window/X;" : "()Lcom/live2d/ui/window/V;";
    }

    @Test
    void rejectsEveryUnreviewedArtifactIdentity() {
        assertTrue(StartupSuppressionProfile.forArtifact(new HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
        assertFalse(StartupSuppressionProfile.forReviewedVersion("9.9.99", ReviewedHostArtifacts.CUBISM_5_3_02)
                .isPresent());
    }
}
