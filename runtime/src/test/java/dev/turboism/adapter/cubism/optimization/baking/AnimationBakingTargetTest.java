package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class AnimationBakingTargetTest {

    @Test
    void resolvesEveryReviewedCubismVersionAndMatchesDigestLookup() {
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final HostArtifactDigest digest =
                    ReviewedHostArtifacts.artifactOf(version).orElseThrow();
            final Optional<AnimationBakingTarget> byDigest = AnimationBakingTarget.of(digest);
            final Optional<AnimationBakingTarget> byVersion = AnimationBakingTarget.forReviewedVersion(version);
            assertTrue(byDigest.isPresent(), "Expected reviewed target for " + version);
            assertEquals(byDigest, byVersion, "Digest and version lookups must match for " + version);
            assertEquals(version, byDigest.get().version());
            assertTrue(byDigest.get().targetOwners().contains(AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER));
            assertTrue(byDigest.get().targetOwners().contains(AnimationBakingTarget.SCENE_INSTANCE_OWNER));
            assertTrue(byDigest.get().targetOwners().contains(AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER));
            assertTrue(byDigest.get().targetOwners().contains(AnimationBakingTarget.GRAPH_EDITOR_OWNER));
            assertTrue(byDigest.get().targetOwners().contains(AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER));
        }
    }

    @Test
    void mapsVersionSpecificBakeCommandMethodsAccurately() {
        final AnimationBakingTarget v5000 =
                AnimationBakingTarget.forReviewedVersion("5.0.00").orElseThrow();
        assertEquals("f", v5000.bakePhysicsMethod());
        assertEquals("e", v5000.bakeMotionSyncMethod());

        final AnimationBakingTarget v5100 =
                AnimationBakingTarget.forReviewedVersion("5.1.00").orElseThrow();
        assertEquals("g", v5100.bakePhysicsMethod());
        assertEquals("f", v5100.bakeMotionSyncMethod());

        final AnimationBakingTarget v5303 =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        assertEquals("h", v5303.bakePhysicsMethod());
        assertEquals("g", v5303.bakeMotionSyncMethod());
    }

    @Test
    void failsClosedOnUnreviewedVersionAndDigest() {
        assertTrue(AnimationBakingTarget.forReviewedVersion("5.9.99").isEmpty());
        final HostArtifactDigest unknown = new HostArtifactDigest(1234L, "0".repeat(64));
        assertTrue(AnimationBakingTarget.of(unknown).isEmpty());
    }

    @Test
    void exposesDotSeparatedBinaryNamesForPremainAlreadyLoadedCheck() {
        final Set<String> names = AnimationBakingTarget.allReviewedTargetClassNames();
        assertFalse(names.isEmpty());
        assertTrue(names.contains("com.live2d.cubism.appCtrlImpl.a"));
        assertTrue(names.contains("com.live2d.cubism.doc.animation.CSceneInstance"));
        assertTrue(names.contains("com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor.GraphEditor"));
        assertTrue(names.stream().noneMatch(name -> name.contains("/")));
    }
}
