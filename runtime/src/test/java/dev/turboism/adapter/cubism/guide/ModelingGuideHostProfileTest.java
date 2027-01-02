package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import org.junit.jupiter.api.Test;

final class ModelingGuideHostProfileTest {

    @Test
    void everyReviewedReleaseResolvesItsObfuscatedGuideSelectors() {
        int resolved = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final ModelingGuideHostProfile profile =
                    ModelingGuideHostProfile.forReviewedVersion(version).orElseThrow();
            final String guideOwner = version.compareTo("5.1.00") < 0
                    ? "com/live2d/cubism/view/context/J"
                    : "com/live2d/cubism/view/context/K";
            final String snapOwner = version.compareTo("5.2.00") < 0
                    ? "com/live2d/cubism/view/context/actionManager/bd"
                    : "com/live2d/cubism/view/context/actionManager/be";
            final String dragMethod = version.compareTo("5.3.04") < 0 ? "aH" : "aK";
            final String viewMethod = version.compareTo("5.3.04") < 0 ? "ab" : "ae";
            assertEquals(guideOwner, profile.guideOwner(), version);
            assertEquals(snapOwner, profile.snapOwner(), version);
            assertEquals(dragMethod, profile.dragDeltaMethod(), version);
            assertEquals(viewMethod, profile.actionViewMethod(), version);
            assertTrue(ModelingGuideHostProfile.targetClasses().get(version).contains(guideOwner), version);
            assertTrue(ModelingGuideHostProfile.targetClasses().get(version).contains(snapOwner), version);
            assertTrue(
                    ModelingGuideHostProfile.targetClasses()
                            .get(version)
                            .contains(ModelingGuideHostProfile.settingsPanelClass()),
                    version);
            resolved++;
        }
        assertTrue(resolved > 0);
        final ModelingGuideHostProfile older =
                ModelingGuideHostProfile.forReviewedVersion("5.3.04").orElseThrow();
        final ModelingGuideHostProfile newer =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        assertTrue(older.sameContract(newer));
    }
}
