package dev.turboism.adapter.cubism.editor.timeline.loopassist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Contract for the reviewed {@code animation-loop-edit-assist} host table: every reviewed Cubism
 * Editor release binds its generation mode ({@code 5.0.00–5.1.03} no-op, {@code 5.2.00–5.2.02}
 * single-step post-sync, {@code 5.2.03–5.3.05} before/after snapshot sync), and unreviewed hosts
 * fail closed.
 */
final class AnimationLoopEditAssistHostProfileTest {

    private static final String SCENE_SOURCE = "com/live2d/cubism/doc/animation/CSceneSource";
    private static final String POST_SYNC_OWNER = "com/live2d/cubism/view/palette/timeline/b/a";
    private static final String SNAPSHOT_OWNER = "com/live2d/cubism/view/palette/timeline/loopAnimation/a";

    @Test
    void bindsEveryReviewedCubismVersion() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, Set.copyOf(AnimationLoopEditAssistHostProfile.supportedVersions()));
    }

    @Test
    void dispatchesExpectedGenerationStrategyAcrossAll21Releases() {
        int noopCount = 0;
        int postSyncCount = 0;
        int snapshotCount = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final AnimationLoopEditAssistHostProfile profile =
                    AnimationLoopEditAssistHostProfile.forVersion(version).orElseThrow();
            assertEquals(version, profile.version());
            assertEquals(SCENE_SOURCE, profile.sceneSourceClass());
            assertTrue(profile.classes().contains(SCENE_SOURCE), version + " must declare CSceneSource");
            if (version.compareTo("5.2.00") < 0) {
                noopCount++;
                assertEquals(AnimationLoopEditAssistHostProfile.Mode.NOOP, profile.mode(), version);
                assertNull(profile.assistOwner(), version);
                assertNull(profile.assistInstanceField(), version);
                assertNull(profile.beforeEditMethod(), version);
                assertNull(profile.afterEditMethod(), version);
                assertTrue(profile.cleanupFields().isEmpty(), version);
                assertFalse(profile.classes().contains(POST_SYNC_OWNER), version);
                assertFalse(profile.classes().contains(SNAPSHOT_OWNER), version);
            } else if (version.compareTo("5.2.03") < 0) {
                postSyncCount++;
                assertEquals(AnimationLoopEditAssistHostProfile.Mode.POST_SYNC, profile.mode(), version);
                assertEquals(POST_SYNC_OWNER, profile.assistOwner(), version);
                assertEquals("a", profile.assistInstanceField(), version);
                assertNull(profile.beforeEditMethod(), version);
                assertEquals("a", profile.afterEditMethod(), version);
                assertEquals(List.of("b", "c", "d", "e", "f"), profile.cleanupFields(), version);
                assertTrue(profile.classes().contains(POST_SYNC_OWNER), version);
                assertFalse(profile.classes().contains(SNAPSHOT_OWNER), version);
            } else {
                snapshotCount++;
                assertEquals(AnimationLoopEditAssistHostProfile.Mode.BEFORE_AFTER_SNAPSHOT, profile.mode(), version);
                assertEquals(SNAPSHOT_OWNER, profile.assistOwner(), version);
                assertEquals("a", profile.assistInstanceField(), version);
                assertEquals("a", profile.beforeEditMethod(), version);
                assertEquals("b", profile.afterEditMethod(), version);
                assertEquals(List.of("b", "c", "d", "e", "f", "h", "i", "j"), profile.cleanupFields(), version);
                assertTrue(profile.classes().contains(SNAPSHOT_OWNER), version);
                assertFalse(profile.classes().contains(POST_SYNC_OWNER), version);
            }
        }
        assertEquals(11, noopCount);
        assertEquals(3, postSyncCount);
        assertEquals(7, snapshotCount);
    }

    @Test
    void unreviewedHostsFailClosed() {
        assertTrue(AnimationLoopEditAssistHostProfile.forVersion("5.9.99").isEmpty());
        assertTrue(AnimationLoopEditAssistHostProfile.forVersion("").isEmpty());
        assertTrue(AnimationLoopEditAssistHostProfile.forVersion(null).isEmpty());
    }
}
