package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.lifecycle.ProjectLifecycleHookContributor;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import org.junit.jupiter.api.Test;

final class TurboismAgentProjectLifecycleAdmissionTest {

    @Test
    void admitsExact5303OnlyAfterFullRuntimeAdmission() {
        final ProjectLifecycleHookContributor contributor = new ProjectLifecycleHookContributor();
        assertTrue(contributor.admitted(HookEnvironments.admitted("5.3.03", true)));
        assertFalse(contributor.admitted(HookEnvironments.admitted("5.3.03", false)));
        assertFalse(contributor.admitted(HookEnvironments.admitted("5.4.00", true)));
        assertTrue(ReviewedHostArtifacts.admitsFullRuntime("5.3.03"));
    }
}
