package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.runtime.RuntimeSettings;
import org.junit.jupiter.api.Test;

class SettingsWindowsArchiveCheckboxesTest {

    @Test
    void togglingArchiveCheckboxesTakesEffectImmediatelyWithoutRestart() {
        final RuntimeSettings defaults =
                SettingsWindows.settingsFromControls(false, "INFO", 100, false, false, false, false, "en", false);
        assertFalse(defaults.writeConfigToProjectFile(), "writeConfigToProjectFile must default to false");
        assertFalse(defaults.useStandaloneFormat(), "useStandaloneFormat must default to false");

        final RuntimeSettings bothEnabled =
                new RuntimeSettings(false, "INFO", 100, false, false, false, false, "en", false, true, true);

        assertFalse(
                SettingsWindows.runtimeRequiresRestart(defaults, bothEnabled),
                "toggling writeConfigToProjectFile and useStandaloneFormat must not require restart");

        final RuntimeSettings safeModeFlipped =
                new RuntimeSettings(true, "INFO", 100, false, false, false, false, "en", false, true, true);
        assertTrue(
                SettingsWindows.runtimeRequiresRestart(defaults, safeModeFlipped),
                "toggling safeMode must still require restart");
    }
}
