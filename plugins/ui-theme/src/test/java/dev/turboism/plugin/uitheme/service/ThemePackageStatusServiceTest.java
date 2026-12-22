package dev.turboism.plugin.uitheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.test.ui.RecordingUiHost;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class ThemePackageStatusServiceTest {

    private static final PluginLocalization ENGLISH =
            loadBundle("/META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
    private static final PluginLocalization JAPANESE =
            loadBundle("/META-INF/turboism/i18n/messages_ja.properties", Locale.JAPANESE);

    @Test
    void checkThemeStatus_emitsInfoWithThemeDetails_whenThemeAvailable() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.empty());
        ThemePackageStatusService service =
                new ThemePackageStatusService(new AvailableThemeStatusReader("aurora", "Aurora"), uiHost, ENGLISH);

        service.checkThemeStatus();

        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.status.available", "INFO", "Theme package available: Aurora (aurora)")),
                uiHost.notifications());
    }

    @Test
    void checkThemeStatus_emitsWarning_whenThemeUnavailable() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.empty());
        ThemePackageStatusService service =
                new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, ENGLISH);

        service.checkThemeStatus();

        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.status.unavailable", "WARNING", "Theme package is not available")),
                uiHost.notifications());
    }

    @Test
    void checkThemeStatus_usesLocalizedMessagesInNonEnglishLocale() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.empty());
        ThemePackageStatusService service =
                new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, JAPANESE);

        service.checkThemeStatus();

        assertEquals(
                List.of(new StatusNotification("ui-theme.package.status.unavailable", "WARNING", "テーマパッケージは利用できません")),
                uiHost.notifications());
    }

    @Test
    void handleThemePackageImport_requestsZipFileShowsConfirmationAndEmitsStarted_whenConfirmed() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.of("themes/aurora.zip"), true);
        ThemePackageStatusService service =
                new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, ENGLISH);

        service.handleThemePackageImport();

        assertEquals(
                List.of(new FileChooserRequest("ui-theme.package.import.file", "Import theme package", List.of("zip"))),
                uiHost.fileRequests());
        assertEquals(
                List.of(new DialogRequest(
                        "ui-theme.package.import.confirm",
                        "Import theme package?",
                        "Import theme package themes/aurora.zip?")),
                uiHost.dialogs());
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.started", "INFO", "Theme package import started: themes/aurora.zip")),
                uiHost.notifications());
    }

    @Test
    void handleThemePackageImport_doesNotConfirmOrNotify_whenNoFileSelected() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.empty(), true);
        ThemePackageStatusService service =
                new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, ENGLISH);

        service.handleThemePackageImport();

        assertEquals(1, uiHost.fileRequests().size());
        assertEquals(List.of(), uiHost.dialogs());
        assertEquals(List.of(), uiHost.notifications());
    }

    @Test
    void handleThemePackageImport_doesNotNotify_whenConfirmationDeclined() {
        RecordingUiHost uiHost = new RecordingUiHost(Optional.of("themes/aurora.zip"), false);
        ThemePackageStatusService service =
                new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, ENGLISH);

        service.handleThemePackageImport();

        assertEquals(1, uiHost.dialogs().size());
        assertEquals(List.of(), uiHost.notifications());
    }

    private static PluginLocalization loadBundle(final String resource, final Locale locale) {
        final Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(ThemePackageStatusServiceTest.class.getResourceAsStream(resource), resource),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to load " + resource, failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                return properties.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return properties.containsKey(key);
            }
        };
    }

    @Test
    void nonEnglishLocalesRenderLocalizedStatusAndImportPrompts() {
        final List<LocaleCase> locales = List.of(
                new LocaleCase("/META-INF/turboism/i18n/messages_ja.properties", Locale.JAPANESE),
                new LocaleCase("/META-INF/turboism/i18n/messages_ko.properties", Locale.KOREAN),
                new LocaleCase("/META-INF/turboism/i18n/messages_zh_Hans.properties", Locale.SIMPLIFIED_CHINESE),
                new LocaleCase("/META-INF/turboism/i18n/messages_zh_Hant.properties", Locale.TRADITIONAL_CHINESE));
        for (LocaleCase localeCase : locales) {
            final PluginLocalization localization = loadBundle(localeCase.resource(), localeCase.locale());
            final RecordingUiHost uiHost = new RecordingUiHost(Optional.of("themes/aurora.zip"), true);
            final ThemePackageStatusService availableService = new ThemePackageStatusService(
                    new AvailableThemeStatusReader("aurora", "Aurora"), uiHost, localization);
            availableService.checkThemeStatus();
            final ThemePackageStatusService unavailableService =
                    new ThemePackageStatusService(new UnavailableThemeStatusReader(), uiHost, localization);
            unavailableService.checkThemeStatus();
            unavailableService.handleThemePackageImport();

            assertFalse(uiHost.notifications().get(0).message().contains("Theme package available"));
            assertFalse(uiHost.notifications().get(1).message().contains("Theme package is not available"));
            assertFalse(uiHost.fileRequests().get(0).title().equals("Import theme package"));
            assertFalse(uiHost.dialogs().get(0).title().equals("Import theme package?"));
            assertFalse(uiHost.dialogs().get(0).body().contains("Import theme package"));
            assertFalse(uiHost.notifications().get(2).message().contains("Theme package import started"));
        }
    }

    private record LocaleCase(String resource, Locale locale) {}

    private record AvailableThemeStatusReader(String themeId, String displayName)
            implements ThemePackageStatusService.ThemeStatusReadCapability {

        @Override
        public Optional<ThemeStatusSnapshot> readStatus() {
            return Optional.of(new ThemeStatusSnapshot(themeId, displayName, true));
        }
    }

    private record UnavailableThemeStatusReader() implements ThemePackageStatusService.ThemeStatusReadCapability {
        @Override
        public Optional<ThemeStatusSnapshot> readStatus() {
            return Optional.empty();
        }
    }
}
