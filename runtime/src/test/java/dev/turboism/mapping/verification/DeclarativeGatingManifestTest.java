package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import org.junit.jupiter.api.Test;

/** Verifies declarative JOGL, validation-lane runtime scope, and file-chooser manifests. */
class DeclarativeGatingManifestTest {

    private static final HostArtifactDigest UNKNOWN_DIGEST = new HostArtifactDigest(1L, "0".repeat(64));

    @Test
    void reviewedJoglQueryAdmitsDeclaredJoglArtifactsAndRejectsOthers() {
        assertFalse(ReviewedHostArtifacts.reviewedJoglArtifacts().isEmpty());
        for (HostArtifactDigest jogl : ReviewedHostArtifacts.reviewedJoglArtifacts()) {
            assertTrue(ReviewedHostArtifacts.isReviewedJogl(jogl));
        }
        assertFalse(ReviewedHostArtifacts.isReviewedJogl(ReviewedHostArtifacts.CUBISM_5_3_03));
        assertFalse(ReviewedHostArtifacts.isReviewedJogl(UNKNOWN_DIGEST));
        assertThrows(NullPointerException.class, () -> ReviewedHostArtifacts.isReviewedJogl(null));
    }

    @Test
    void validationLanesManifestDrivesEditorModelRuntimeScope() {
        assertTrue(ValidationLanesVerificationManifest.RUNTIME_SCOPE_VERSIONS.contains("5.3.03"));
        assertTrue(ValidationLanesVerificationManifest.admitsRuntimeScope(ReviewedHostArtifacts.CUBISM_5_3_03));
        assertTrue(ValidationLanesVerificationManifest.admitsRuntimeScopeVersion("5.3.03"));
        assertFalse(ValidationLanesVerificationManifest.admitsRuntimeScope(ReviewedHostArtifacts.CUBISM_5_2_03));
        assertFalse(ValidationLanesVerificationManifest.admitsRuntimeScope(UNKNOWN_DIGEST));
        assertFalse(ValidationLanesVerificationManifest.admitsRuntimeScope(null));

        assertNotNull(EditorModelRuntimeScope.runtimeScopeFor(ReviewedHostArtifacts.CUBISM_5_3_03));
        assertNull(EditorModelRuntimeScope.runtimeScopeFor(ReviewedHostArtifacts.CUBISM_5_2_03));
        assertNull(EditorModelRuntimeScope.runtimeScopeFor(UNKNOWN_DIGEST));
        assertNull(EditorModelRuntimeScope.runtimeScopeFor(null));
    }

    @Test
    void fileChooserHistoryManifestCoversAllReviewedArtifactsAndFailsClosed() {
        assertEquals(
                21,
                FileChooserHistoryVerificationManifest.reviewedCubismVersions().size());
        for (HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            assertTrue(
                    FileChooserHistoryVerificationManifest.isReviewedArtifact(artifact),
                    "expected reviewed artifact to be admitted: " + artifact);
            assertTrue(
                    FileChooserHistoryHostProfile.forArtifact(artifact).isPresent(),
                    "expected profile for reviewed artifact: " + artifact);
        }
        assertFalse(FileChooserHistoryVerificationManifest.isReviewedArtifact(UNKNOWN_DIGEST));
        assertFalse(FileChooserHistoryVerificationManifest.isReviewedArtifact(null));
        assertTrue(FileChooserHistoryHostProfile.forArtifact(UNKNOWN_DIGEST).isEmpty());
        assertTrue(FileChooserHistoryHostProfile.forReviewedVersion("5.9.99").isEmpty());
    }
}
