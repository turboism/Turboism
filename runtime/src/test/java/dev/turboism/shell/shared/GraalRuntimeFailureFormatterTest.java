package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class GraalRuntimeFailureFormatterTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> ALL_GRAAL_CODES = List.of(
            "GRAAL_RUNTIME_ARCHIVE_REJECTED",
            "GRAAL_RUNTIME_ARCHIVE_TOO_LARGE",
            "GRAAL_RUNTIME_BUSY",
            "GRAAL_RUNTIME_CANCELLED",
            "GRAAL_RUNTIME_DOWNLOAD_FAILED",
            "GRAAL_RUNTIME_DOWNLOAD_TIMEOUT",
            "GRAAL_RUNTIME_DOWNLOAD_URI_REJECTED",
            "GRAAL_RUNTIME_HASH_MISMATCH",
            "GRAAL_RUNTIME_HOST_PROBE_FAILED",
            "GRAAL_RUNTIME_INSTALL_FAILED",
            "GRAAL_RUNTIME_INVALID",
            "GRAAL_RUNTIME_PATH_REJECTED",
            "GRAAL_RUNTIME_PLATFORM_UNSUPPORTED",
            "GRAAL_RUNTIME_RECOVERY_FAILED",
            "GRAAL_RUNTIME_RECOVERY_REQUIRED",
            "GRAAL_RUNTIME_REDIRECT_REJECTED",
            "GRAAL_RUNTIME_REMOVE_FAILED",
            "GRAAL_RUNTIME_ROLLBACK_FAILED",
            "GRAAL_RUNTIME_SIZE_MISMATCH",
            "GRAAL_RUNTIME_UNAVAILABLE",
            "GRAAL_RUNTIME_FUTURE_UNKNOWN_CODE");

    @Test
    void everyGraalStatusCodeMapsToPlainLocalizedMessageInAllBundles() throws IOException {
        for (String bundlePath : ALL_BUNDLES) {
            final Properties props = loadBundle(bundlePath);
            final PluginLocalization i18n = localizationFrom(props);

            for (String code : ALL_GRAAL_CODES) {
                final String key = GraalRuntimeFailureFormatter.messageKeyFor(code);
                assertTrue(props.containsKey(key), bundlePath + " is missing key " + key + " for " + code);
                final String formatted = GraalRuntimeFailureFormatter.format(i18n, code);
                assertNotNull(formatted, bundlePath + " returned null for " + code);
                assertFalse(formatted.isBlank(), bundlePath + " returned blank for " + code);
                assertFalse(
                        formatted.contains("GRAAL_RUNTIME_"),
                        bundlePath + " exposed raw status code for " + code + ": " + formatted);
                assertFalse(
                        formatted.equals(key), bundlePath + " returned unresolved key for " + code + ": " + formatted);
            }

            final String nullFormatted = GraalRuntimeFailureFormatter.format(i18n, null);
            assertFalse(nullFormatted.isBlank(), bundlePath + " returned blank for null code");
            assertFalse(nullFormatted.contains("GRAAL_RUNTIME_"));

            final String blankFormatted = GraalRuntimeFailureFormatter.format(i18n, "   ");
            assertFalse(blankFormatted.isBlank(), bundlePath + " returned blank for blank code");
            assertFalse(blankFormatted.contains("GRAAL_RUNTIME_"));
        }
    }

    private static Properties loadBundle(final String resourcePath) throws IOException {
        final Properties props = new Properties();
        try (InputStream stream =
                GraalRuntimeFailureFormatterTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "Missing resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        return props;
    }

    private static PluginLocalization localizationFrom(final Properties props) {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }
}
