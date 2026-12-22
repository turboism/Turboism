package dev.turboism.plugin.uitheme.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.test.plugin.RecordingPluginLogger;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ThemeDiagnosticFormatterTest {

    @Test
    void mapsEveryArchiveStorageUserFileAndFallbackCodeToLocalizedPlainLanguageAndLogsRawCode() {
        final PluginLocalization en =
                ThemeManagerServiceTest.bundleLocalization("messages_en.properties", Locale.ENGLISH);
        final PluginLocalization zhHans =
                ThemeManagerServiceTest.bundleLocalization("messages_zh_Hans.properties", Locale.SIMPLIFIED_CHINESE);

        final List<String> archiveCodes = List.of(
                "ARCHIVE_TOO_LARGE",
                "ARCHIVE_ENTRY_LIMIT",
                "ARCHIVE_ENTRY_TOO_LARGE",
                "ARCHIVE_INVALID",
                "PACKAGE_INVALID");
        for (String code : archiveCodes) {
            assertMappedAndLogged(en, code, "INVALID");
            assertMappedAndLogged(zhHans, code, "INVALID");
        }

        for (StorageErrorCode code : StorageErrorCode.values()) {
            assertMappedAndLogged(en, code.name(), "FAILED");
            assertMappedAndLogged(zhHans, code.name(), "FAILED");
        }

        for (UserFileErrorCode code : UserFileErrorCode.values()) {
            assertMappedAndLogged(en, code.name(), "FAILED");
            assertMappedAndLogged(zhHans, code.name(), "FAILED");
        }

        for (String outcome : List.of("UNAVAILABLE", "INVALID", "FAILED", "APPLY_FAILED", "RESTORE_FAILED")) {
            final RecordingPluginLogger logger = new RecordingPluginLogger();
            final ThemeDiagnosticFormatter formatter = new ThemeDiagnosticFormatter(en, logger);
            final String message = formatter.format("op", Optional.empty(), outcome);
            assertFalse(message.isBlank(), outcome);
            assertFalse(message.contains(outcome), "Raw outcome leaked: " + message);
            assertFalse(message.startsWith("theme.diagnostic."), "Unresolved key: " + message);
            assertTrue(
                    logger.messages().stream().anyMatch(entry -> entry.contains(outcome)),
                    "Expected raw outcome in log for " + outcome);
        }
    }

    @Test
    void unknownDiagnosticFallsBackToLocalizedReasonWithoutLeakingRawCode() {
        final PluginLocalization en =
                ThemeManagerServiceTest.bundleLocalization("messages_en.properties", Locale.ENGLISH);
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final ThemeDiagnosticFormatter formatter = new ThemeDiagnosticFormatter(en, logger);

        final String message = formatter.format("apply", Optional.of("appearance.unavailable"), "APPLY_FAILED");
        assertFalse(message.contains("appearance.unavailable"), message);
        assertFalse(message.contains("APPLY_FAILED"), message);
        assertTrue(message.equals(en.text("theme.diagnostic.applyFailed")), message);
        assertTrue(logger.messages().stream().anyMatch(e -> e.contains("appearance.unavailable")));

        final String fullyUnknown = formatter.format("custom", Optional.of("INTERNAL_WEIRD_CODE"), "SOMETHING_ELSE");
        assertFalse(fullyUnknown.contains("INTERNAL_WEIRD_CODE"), fullyUnknown);
        assertFalse(fullyUnknown.contains("SOMETHING_ELSE"), fullyUnknown);
        assertTrue(fullyUnknown.equals(en.text("theme.diagnostic.unknown")), fullyUnknown);
    }

    private static void assertMappedAndLogged(
            final PluginLocalization localization, final String code, final String fallbackOutcome) {
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final ThemeDiagnosticFormatter formatter = new ThemeDiagnosticFormatter(localization, logger);
        final String message = formatter.format("test", Optional.of(code), fallbackOutcome);
        assertFalse(message.isBlank(), code);
        assertFalse(message.contains(code), "Raw code leaked: " + code + " -> " + message);
        assertFalse(message.startsWith("theme.diagnostic."), "Unresolved key: " + message);
        assertTrue(
                logger.messages().stream().anyMatch(entry -> entry.contains(code)),
                "Expected raw code logged for " + code);
    }
}
