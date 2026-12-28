package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.runtime.RuntimeSettings;
import org.junit.jupiter.api.Test;

class SettingsWindowsArchiveCheckboxesTest {

    @Test
    void togglingArchiveCheckboxesTakesEffectImmediatelyWithoutRestart() {
        final RuntimeSettings baseline =
                new RuntimeSettings(false, "INFO", 100, false, false, false, false, "en", false, true, false);
        final RuntimeSettings bothFlipped =
                new RuntimeSettings(false, "INFO", 100, false, false, false, false, "en", false, false, true);

        assertFalse(
                SettingsWindows.runtimeRequiresRestart(baseline, bothFlipped),
                "toggling writeConfigToProjectFile and useStandaloneFormat must not require restart");

        final RuntimeSettings safeModeFlipped =
                new RuntimeSettings(true, "INFO", 100, false, false, false, false, "en", false, false, true);
        assertTrue(
                SettingsWindows.runtimeRequiresRestart(baseline, safeModeFlipped),
                "toggling safeMode must still require restart");
    }
}
