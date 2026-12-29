package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandCatalog;
import dev.turboism.sdk.cubism.command.EditorCommand;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Guards the {@code command.<id>} catalog keys: every {@link EditorCommand} constant has a
 * localized name in every shipped locale.
 */
class CommandPaletteI18nTest {

    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void everyEditorCommandHasANameInEveryLocale() throws IOException {
        for (final Map.Entry<String, String> catalog : CATALOGS.entrySet()) {
            final Properties properties = readCatalog(catalog.getKey());
            for (final EditorCommand command : EditorCommand.values()) {
                final String key = CommandCatalog.key(command);
                assertTrue(properties.containsKey(key), catalog.getKey() + " is missing a name for " + command.name());
                assertFalse(properties.getProperty(key).isBlank(), "blank name for " + key);
            }
        }
    }

    @Test
    void everyBaselineKeyExistsInEveryLocale() throws IOException {
        final java.util.List<String> baselineKeys;
        try (InputStream stream = CommandPaletteI18nTest.class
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

    @Test
    void everyLocaleSurfacesEntitySearchHintsAndContextualEmptyStates() throws IOException {
        for (final String locale : CATALOGS.keySet()) {
            final Properties properties = readCatalog(locale);
            final String hint = properties.getProperty("palette.hint", "");
            final String footer = properties.getProperty("palette.footer.hints", "");
            assertTrue(hint.contains("@"), locale + " palette.hint must mention @ entity search: " + hint);
            assertTrue(footer.contains("@"), locale + " palette.footer.hints must mention @ entity search: " + footer);

            assertFalse(
                    properties
                            .getProperty("palette.empty.entity.no-model.title", "")
                            .isBlank(),
                    locale + " missing palette.empty.entity.no-model.title");
            assertTrue(
                    properties
                            .getProperty("palette.empty.entity.no-model.hint", "")
                            .contains(".cmo3"),
                    locale + " palette.empty.entity.no-model.hint should guide opening a .cmo3 model");
            assertFalse(
                    properties.getProperty("palette.empty.entity.title", "").isBlank(),
                    locale + " missing palette.empty.entity.title");
            final String entityEmptyHint = properties.getProperty("palette.empty.entity.hint", "");
            assertTrue(entityEmptyHint.contains("@mesh"), locale + " entity empty hint missing @mesh");
            assertTrue(entityEmptyHint.contains("@def"), locale + " entity empty hint missing @def");
            assertTrue(entityEmptyHint.contains("@part"), locale + " entity empty hint missing @part");
            assertTrue(entityEmptyHint.contains("@param"), locale + " entity empty hint missing @param");
        }
    }

    private static Properties readCatalog(final String id) throws IOException {
        try (InputStream stream = CommandPaletteI18nTest.class.getClassLoader().getResourceAsStream(CATALOGS.get(id))) {
            assertTrue(stream != null, "missing catalog " + id);
            final Properties properties = new Properties();
            properties.load(new StringReader(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            return properties;
        }
    }
}
