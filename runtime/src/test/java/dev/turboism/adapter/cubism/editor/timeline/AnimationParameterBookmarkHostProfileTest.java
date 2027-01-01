package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.ow.OwViewerSessionKernel;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Contract for the reviewed Animator parameter bookmark host table: every reviewed Cubism Editor
 * release binds a complete symbol set, the {@code getLabelHandler()} owner follows the
 * {@code 5.2.00} generation shift, and an unreviewed host fails closed before any host class
 * loads.
 */
final class AnimationParameterBookmarkHostProfileTest {

    private static final String LABEL_HANDLER_LEGACY =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/adapters/k";
    private static final String LABEL_HANDLER_MODERN =
            "com/live2d/cubism/view/palette/scene/parameterBookmark/adapters/l";

    @Test
    void bindsEveryReviewedCubismVersion() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, Set.copyOf(AnimationParameterBookmarkHostProfile.supportedVersions()));
    }

    @Test
    void resolvesEveryDeclaredSymbolForEveryReviewedVersion() {
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final AnimationParameterBookmarkHostProfile profile =
                    AnimationParameterBookmarkHostProfile.forVersion(version).orElseThrow();
            assertEquals(version, profile.version());
            for (final AnimationParameterBookmarkMember member : AnimationParameterBookmarkMember.values()) {
                final String symbol = profile.symbol(member);
                assertFalse(symbol == null || symbol.isBlank(), version + " declares no value for " + member.key());
            }
            assertTrue(
                    profile.classes().contains(profile.labelHandlerClass()),
                    version + " must declare its label handler class");
        }
    }

    @Test
    void labelHandlerClassFollowsTheCubism52GenerationShift() {
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final AnimationParameterBookmarkHostProfile profile =
                    AnimationParameterBookmarkHostProfile.forVersion(version).orElseThrow();
            final boolean legacy = version.compareTo("5.2.00") < 0;
            final String expected = legacy ? LABEL_HANDLER_LEGACY : LABEL_HANDLER_MODERN;
            final String other = legacy ? LABEL_HANDLER_MODERN : LABEL_HANDLER_LEGACY;
            assertEquals(expected, profile.labelHandlerClass(), version + " label handler");
            assertTrue(profile.classes().contains(expected), version + " must declare " + expected);
            assertFalse(profile.classes().contains(other), version + " must not declare " + other);
        }
    }

    @Test
    void unreviewedHostsFailClosed() {
        assertTrue(AnimationParameterBookmarkHostProfile.forVersion("5.9.99").isEmpty());
        assertTrue(AnimationParameterBookmarkHostProfile.forVersion("").isEmpty());
        assertTrue(AnimationParameterBookmarkHostProfile.forVersion(null).isEmpty());
    }

    @Test
    void bridgeRequiresAHostClassLoader() {
        assertEquals(Optional.empty(), NativeAnimationParameterBookmarkService.createForHost("5.3.05", null));
        assertTrue(NativeAnimationParameterBookmarkService.createForHost(
                        "5.9.99", getClass().getClassLoader())
                .isEmpty());
    }

    @Test
    void bridgeFailsClosedWithoutReviewedHostClasses() {
        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> NativeAnimationParameterBookmarkService.createForHost(
                        "5.3.05", getClass().getClassLoader()));
        assertTrue(failure.getMessage().contains("Reviewed Cubism host class is missing"), failure.getMessage());
    }

    @Test
    void liveServiceFailsClosedWithoutABoundHostGeneration() {
        final String previousVersion = OwViewerSessionKernel.activeHostVersion();
        final ClassLoader previousLoader = OwViewerSessionKernel.hostClassLoader();
        OwViewerSessionKernel.clearHostForTest();
        try {
            final AnimationParameterBookmarkService live = NativeAnimationParameterBookmarkService.createLiveService();
            final IllegalStateException failure = assertThrows(IllegalStateException.class, live::scene);
            assertTrue(
                    failure.getMessage().contains("Animator parameter bookmark service is unavailable"),
                    failure.getMessage());
            assertThrows(IllegalStateException.class, live::scenes);
        } finally {
            OwViewerSessionKernel.configureHost(previousVersion, previousLoader);
        }
    }
}
