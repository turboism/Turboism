package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import org.junit.jupiter.api.Test;

class VerifiedOwPreviewCallbackHookInstallerTest {

    @Test
    void resolvesHookTargetOnlyForReviewed5203AndNewerReleases() {
        int supported = 0;
        int legacy = 0;
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final var target = OwPreviewCameraScaleHookTarget.of(artifact);
            if (version.compareTo("5.2.03") >= 0) {
                assertTrue(target.isPresent(), "expected OW preview callback target on " + version);
                assertEquals(1, target.get().targetClasses().size());
                assertEquals("setOnCameraScaleChanged", target.get().setOnCameraScaleChangedMethod());
                supported++;
            } else {
                assertFalse(target.isPresent(), "expected no OW preview callback target on legacy " + version);
                legacy++;
            }
        }
        assertTrue(supported > 0, "expected reviewed 5.2.03+ releases");
        assertTrue(legacy > 0, "expected reviewed pre-5.2.03 releases");
    }
}
