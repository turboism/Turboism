package dev.turboism.plugin.recentprojectboard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** Guards that every baseline i18n key exists and is non-blank in every shipped locale. */
final class RecentProjectBoardI18nTest {

    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void everyBaselineKeyExistsInEveryLocale() throws IOException {
        final List<String> baselineKeys;
        try (InputStream stream = RecentProjectBoardI18nTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertTrue(stream != null, "missing baseline-keys.txt");
            baselineKeys = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty())
                    .toList();
        }
        assertFalse(baselineKeys.isEmpty(), "baseline-keys.txt must not be empty");
        for (final Map.Entry<String, String> catalog : CATALOGS.entrySet()) {
            final Properties properties = readCatalog(catalog.getKey());
            for (final String key : baselineKeys) {
                assertTrue(properties.containsKey(key), catalog.getKey() + " is missing baseline key " + key);
                assertFalse(properties.getProperty(key).isBlank(), catalog.getKey() + " has blank value for " + key);
            }
        }
    }

    private static Properties readCatalog(final String id) throws IOException {
        try (InputStream stream =
                RecentProjectBoardI18nTest.class.getClassLoader().getResourceAsStream(CATALOGS.get(id))) {
            assertTrue(stream != null, "missing catalog " + id);
            final Properties properties = new Properties();
            properties.load(new StringReader(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            return properties;
        }
    }
}
