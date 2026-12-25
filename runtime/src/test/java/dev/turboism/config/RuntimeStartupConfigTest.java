package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeStartupConfigTest {

    @TempDir
    Path temporaryHome;

    @Test
    void missingGlobalConfigDefaultsEveryStartupSuppressionOn() {
        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertFalse(config.safeMode());
        assertTrue(config.skipStartupUpdateCheck());
        assertTrue(config.skipStartupSplash());
        assertTrue(config.skipStartupInformation());
    }

    @Test
    void missingStartupKeysDefaultOnAndExplicitFalseOptsOut() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": false,
              "hooks": {
                "startup": {
                  "skipSplash": false
                }
              }
            }
            """);

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertTrue(config.skipStartupUpdateCheck());
        assertFalse(config.skipStartupSplash());
        assertTrue(config.skipStartupInformation());
    }

    @Test
    void explicitFalseForEverySwitchRequestsNoSuppression() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": false,
              "hooks": {
                "startup": {
                  "skipUpdateCheck": false,
                  "skipSplash": false,
                  "skipInformation": false
                }
              }
            }
            """);

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertFalse(config.skipStartupUpdateCheck());
        assertFalse(config.skipStartupSplash());
        assertFalse(config.skipStartupInformation());
    }

    @Test
    void loadsExplicitStartupControlsFromTheCanonicalGlobalConfig() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": false,
              "hooks": {
                "startup": {
                  "skipUpdateCheck": true,
                  "skipSplash": true,
                  "skipInformation": true
                }
              }
            }
            """);

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertFalse(config.safeMode());
        assertTrue(config.skipStartupUpdateCheck());
        assertTrue(config.skipStartupSplash());
        assertTrue(config.skipStartupInformation());
    }

    @Test
    void ignoresLegacyRuntimeConfig() throws Exception {
        final Path legacyDirectory = Files.createDirectories(temporaryHome.resolve("config"));
        Files.writeString(legacyDirectory.resolve("runtime.json"), configJson(true));

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertFalse(config.safeMode());
    }

    @Test
    void sessionSafeModeOverrideDisablesStartupHooksWithoutMutatingConfigFile() throws Exception {
        final Path configPath = temporaryHome.resolve("config.json");
        final String original = configJson(false);
        Files.writeString(configPath, original);

        final RuntimeStartupConfig loaded = RuntimeStartupConfig.load(temporaryHome);
        assertFalse(loaded.safeMode());

        final RuntimeStartupConfig overridden = loaded.withSafeModeOverride(true);
        assertTrue(overridden.safeMode());
        assertFalse(overridden.skipStartupUpdateCheck());
        assertFalse(overridden.skipStartupSplash());
        assertFalse(overridden.skipStartupInformation());
        assertEquals(original, Files.readString(configPath));
    }

    private static String configJson(final boolean safeMode) {
        return """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": %s,
              "hooks": { "startup": {} }
            }
            """.formatted(safeMode);
    }

    @Test
    void preservesSafetyControlsWhenAnyStartupFieldHasTheWrongType() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": true,
              "hooks": {
                "disabledIds": ["test.hook"],
                "startup": {
                  "skipUpdateCheck": "true",
                  "skipSplash": true,
                  "skipInformation": true
                }
              }
            }
            """);
        final List<String> diagnostics = new ArrayList<>();

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome, diagnostics::add);

        assertTrue(config.safeMode());
        assertEquals(java.util.Set.of("test.hook"), config.disabledHookIds());
        assertFalse(config.skipStartupUpdateCheck());
        assertFalse(config.skipStartupSplash());
        assertFalse(config.skipStartupInformation());
        assertEquals(List.of("RUNTIME_STARTUP_CONFIG_INVALID"), diagnostics);
    }

    @Test
    void rejectsUnknownNestedStartupFieldsAsOneInvalidPolicy() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "hooks": {
                "startup": {
                  "skipUpdateCheck": true,
                  "unexpected": true
                }
              }
            }
            """);
        final List<String> diagnostics = new ArrayList<>();

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome, diagnostics::add);

        assertFalse(config.skipStartupUpdateCheck());
        assertFalse(config.skipStartupSplash());
        assertFalse(config.skipStartupInformation());
        assertEquals(List.of("RUNTIME_STARTUP_CONFIG_INVALID"), diagnostics);
    }

    @Test
    void unreadableAndRejectedConfigEnableSafeMode() throws Exception {
        final Path config = temporaryHome.resolve("config.json");
        final List<String> diagnostics = new ArrayList<>();
        Files.writeString(config, "{");
        assertTrue(RuntimeStartupConfig.load(temporaryHome, diagnostics::add).safeMode());
        assertEquals(List.of("RUNTIME_STARTUP_CONFIG_UNREADABLE"), diagnostics);
        diagnostics.clear();
        Files.writeString(config, " ".repeat(65537));
        assertTrue(RuntimeStartupConfig.load(temporaryHome, diagnostics::add).safeMode());
        assertEquals(List.of("RUNTIME_STARTUP_CONFIG_FILE_REJECTED"), diagnostics);
        Files.delete(config);
        Files.createDirectory(config);
        assertTrue(RuntimeStartupConfig.load(temporaryHome).safeMode());
    }

    @Test
    void readsBoundedHookKillSwitch() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "hooks": { "disabledIds": ["cubism.mesh.mirror-axis"] }
            }
            """);

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertFalse(config.hookEnabled("cubism.mesh.mirror-axis"));
        assertTrue(config.hookEnabled("cubism.parameter.lifecycle"));
    }

    @Test
    void safeModeOverridesEveryRequestedStartupSuppression() throws Exception {
        Files.writeString(temporaryHome.resolve("config.json"), """
            {
              "format": "turboism.runtime.config",
              "schemaVersion": 1,
              "worktreeId": "startup-test",
              "safeMode": true,
              "hooks": {
                "startup": {
                  "skipUpdateCheck": true,
                  "skipSplash": true,
                  "skipInformation": true
                }
              }
            }
            """);

        final RuntimeStartupConfig config = RuntimeStartupConfig.load(temporaryHome);

        assertTrue(config.safeMode());
        assertTrue(config.requestedSkipStartupUpdateCheck());
        assertTrue(config.requestedSkipStartupSplash());
        assertTrue(config.requestedSkipStartupInformation());
        assertFalse(config.skipStartupUpdateCheck());
        assertFalse(config.skipStartupSplash());
        assertFalse(config.skipStartupInformation());
    }
}
