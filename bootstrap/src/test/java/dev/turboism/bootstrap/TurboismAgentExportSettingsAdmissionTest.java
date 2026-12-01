package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Covers the export-settings admission gate in {@link ExportSettingsHookContributor}. */
final class TurboismAgentExportSettingsAdmissionTest {

    @Test
    void exportSettingsFollowOrdinaryReviewedAdmission() {
        final ExportSettingsHookContributor contributor = new ExportSettingsHookContributor();
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.2.03", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.3.02", true)));
        assertTrue(contributor.admitted(HookEnvironments.resolved("5.3.03", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3.02", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.2.03", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3.03", false)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.0.00", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.0.06", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3", true)));
        assertFalse(contributor.admitted(HookEnvironments.resolved("5.3.02.1", true)));
    }

    @Test
    void aHostWithoutResolutionNeverReachesTheHook() {
        final ExportSettingsHookContributor contributor = new ExportSettingsHookContributor();
        assertFalse(contributor.admitted(HookEnvironments.admitted("5.3.03", true)));
    }
}
