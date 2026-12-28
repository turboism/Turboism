package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.runtime.RuntimeSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeSettingsArchiveOptionsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path home;

    @Test
    void archiveSettingsDefaultCorrectlyPersistAndNotifyImmediatelyOnSave() throws Exception {
        final List<DocumentArchiveSettings> callbacks = new ArrayList<>();
        final RuntimeSettingsFileService service = new RuntimeSettingsFileService(
                home, () -> {}, ignored -> {}, ignored -> {}, ignored -> {}, callbacks::add);

        final RuntimeSettings defaults = service.read();
        assertTrue(defaults.writeConfigToProjectFile());
        assertFalse(defaults.useStandaloneFormat());

        final RuntimeSettings updated = new RuntimeSettings(
                defaults.safeMode(),
                defaults.logLevel(),
                defaults.maxLogStorageMiB(),
                defaults.skipStartupUpdateCheck(),
                defaults.skipStartupSplash(),
                defaults.skipStartupInformation(),
                defaults.separateExportSaveDirectory(),
                defaults.locale(),
                defaults.useTextIcon(),
                false,
                true);
        service.save(updated);

        final RuntimeSettings reloaded = service.read();
        assertFalse(reloaded.writeConfigToProjectFile());
        assertTrue(reloaded.useStandaloneFormat());

        assertEquals(1, callbacks.size());
        assertEquals(new DocumentArchiveSettings(false, true), callbacks.get(0));

        final JsonNode configJson = JSON.readTree(Files.readString(home.resolve("config.json")));
        assertFalse(
                configJson.path(RuntimeConfigKeys.WRITE_CONFIG_TO_PROJECT_FILE).asBoolean(true));
        assertTrue(configJson.path(RuntimeConfigKeys.USE_STANDALONE_FORMAT).asBoolean(false));
    }

    @Test
    void validatorAcceptsBooleanArchiveFieldsAndRejectsNonBooleans() throws Exception {
        final RuntimeConfigValidator validator = new RuntimeConfigValidator();
        final JsonNode valid = JSON.readTree("""
                {
                  "format": "turboism.runtime.config",
                  "schemaVersion": 1,
                  "worktreeId": "archive-test",
                  "pluginDirs": ["plugins"],
                  "logLevel": "INFO",
                  "safeMode": false,
                  "hooks": {"disabledIds": [], "denylistedClasses": [], "startup": {}},
                  "writeConfigToProjectFile": false,
                  "useStandaloneFormat": true
                }
                """);
        assertTrue(validator.validate(valid).isEmpty());

        final JsonNode invalid = JSON.readTree("""
                {
                  "format": "turboism.runtime.config",
                  "schemaVersion": 1,
                  "worktreeId": "archive-test",
                  "pluginDirs": ["plugins"],
                  "logLevel": "INFO",
                  "safeMode": false,
                  "hooks": {"disabledIds": [], "denylistedClasses": [], "startup": {}},
                  "writeConfigToProjectFile": "yes",
                  "useStandaloneFormat": 1
                }
                """);
        final var errors = validator.validate(invalid);
        assertEquals(2, errors.size());
    }
}
