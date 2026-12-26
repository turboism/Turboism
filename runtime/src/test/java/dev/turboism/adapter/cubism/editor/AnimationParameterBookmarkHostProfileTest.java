package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnimationParameterBookmarkHostProfileTest {

    private static final Set<String> LEGACY_50_51_VERSIONS = Set.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03");

    @Test
    void coversAll21ReviewedCubismVersionsWithExactLabelHandlerSplit() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertEquals(21, reviewed.size());
        assertEquals(reviewed, AnimationParameterBookmarkHostProfile.reviewedVersions());

        for (final String version : reviewed) {
            final AnimationParameterBookmarkHostProfile profile =
                    AnimationParameterBookmarkHostProfile.forVersion(version).orElseThrow();
            assertEquals(version, profile.version());
            assertEquals(
                    "com.live2d.cubism.view.palette.scene.parameterBookmark.ParameterBookmarkLabelSet",
                    profile.labelSetClass());
            assertEquals(
                    "com.live2d.cubism.view.palette.scene.parameterBookmark.ParameterBookmarkLabelCarrierTrackSet",
                    profile.carrierTrackSetClass());
            assertEquals(
                    "com.live2d.cubism.view.palette.scene.parameterBookmark.CustomParameterBookmarkLabelController",
                    profile.controllerClass());
            assertEquals(
                    "com.live2d.cubism.view.palette.scene.parameterBookmark.adapters.CustomListKeyObject",
                    profile.keyObjectClass());

            if (LEGACY_50_51_VERSIONS.contains(version)) {
                assertEquals(
                        "com.live2d.cubism.view.palette.scene.parameterBookmark.adapters.k",
                        profile.labelHandlerClass(),
                        "Expected adapters.k on " + version);
                assertEquals(
                        "com.live2d.cubism.view.palette.scene.parameterBookmark.adapters.g",
                        profile.labelHandlerEntryClass(),
                        "Expected adapters.g on " + version);
            } else {
                assertEquals(
                        "com.live2d.cubism.view.palette.scene.parameterBookmark.adapters.l",
                        profile.labelHandlerClass(),
                        "Expected adapters.l on " + version);
                assertEquals(
                        "com.live2d.cubism.view.palette.scene.parameterBookmark.adapters.h",
                        profile.labelHandlerEntryClass(),
                        "Expected adapters.h on " + version);
            }
        }
    }

    @Test
    void unreviewedVersionFailsClosedWithEmptyOptional() {
        assertTrue(AnimationParameterBookmarkHostProfile.forVersion("4.2.04").isEmpty());
        assertTrue(AnimationParameterBookmarkHostProfile.forVersion("9.9.99").isEmpty());
    }
}
