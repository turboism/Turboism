package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.ui.ControlAppearanceHookContributor;
import org.junit.jupiter.api.Test;

/** Covers the control-appearance admission gate in {@link ControlAppearanceHookContributor}. */
final class VerifiedControlAppearanceHookInstallerProfileTest {

    @Test
    void controlAppearanceFollowsItsAdmittedSlice() {
        final ControlAppearanceHookContributor contributor = new ControlAppearanceHookContributor();
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.0.00", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.0.06", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.1.00", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.2.03", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.3.04", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.0.00", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.4.00", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3", true)));
    }

    @Test
    void aHostWithoutResolutionNeverReachesTheHook() {
        final ControlAppearanceHookContributor contributor = new ControlAppearanceHookContributor();
        assertFalse(contributor.admitted(HookEnvironments.admitted("5.3.03", true)));
    }
}
