package dev.turboism.plugin.historypanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** Relation-phrase placeholder coverage for every History Panel locale catalog. */
class HistoryPanelI18nTest {
    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void relationPhrasesCarryBothPatternMarkersInEveryLocale() throws IOException {
        for (final Map.Entry<String, String> catalog : CATALOGS.entrySet()) {
            final Properties properties = readCatalog(catalog.getKey());
            for (final String key : properties.stringPropertyNames()) {
                if (!key.startsWith("history.relation.")) {
                    continue;
                }
                final String value = properties.getProperty(key);
                assertTrue(value.contains("{0}"), key + " must carry the particle marker");
                assertEquals(1, value.split("\\{1\\}", -1).length - 1, key + " must carry exactly one parent marker");
            }
        }
    }

    @Test
    void formatsTheHistoryCountInEveryLocale() throws IOException {
        for (final String id : CATALOGS.keySet()) {
            final var locale = Locale.forLanguageTag(id.replace('_', '-'));
            final var format = new MessageFormat(readCatalog(id).getProperty("history.panel.count"), locale);
            assertTrue(format.format(new Object[] {203}).contains("203"), id);
        }
        final var chinese =
                new MessageFormat(readCatalog("zh_Hans").getProperty("history.panel.count"), Locale.SIMPLIFIED_CHINESE);
        assertEquals("203 条", chinese.format(new Object[] {203}));
    }

    @Test
    void everyCatalogedTargetAndPropertyHasKeysInEveryLocaleAndBaseline() throws IOException {
        final java.util.List<String> requiredKeys = java.util.List.of(
                // Target types
                "history.target.art-mesh",
                "history.target.art-path",
                "history.target.warp-deformer",
                "history.target.rotation-deformer",
                "history.target.part",
                "history.target.glue",
                "history.target.parameter",
                "history.target.parameter-group",
                "history.target.document",
                // Properties
                "history.property.opacity",
                "history.property.draw-order",
                "history.property.multiply-color",
                "history.property.screen-color",
                "history.property.vertex-positions",
                "history.property.control-point-positions",
                "history.property.translation",
                "history.property.name",
                "history.property.id",
                "history.property.visible",
                "history.property.locked",
                "history.property.culling",
                "history.property.mesh-topology",
                "history.property.keyforms",
                "history.property.label-color",
                "history.property.brush-guid",
                "history.property.curve-type",
                "history.property.value",
                "history.property.intensity",
                "history.property.drawable-a",
                "history.property.drawable-b",
                "history.property.col",
                "history.property.row",
                "history.property.angle",
                "history.property.origin",
                "history.property.scale",
                "history.property.reflect-x",
                "history.property.reflect-y",
                "history.property.selection");

        for (final String localeId : CATALOGS.keySet()) {
            final Properties properties = readCatalog(localeId);
            for (final String key : requiredKeys) {
                final String value = properties.getProperty(key);
                assertTrue(
                        value != null && !value.isBlank(), "Locale " + localeId + " missing or blank i18n key: " + key);
            }
        }

        try (InputStream stream = HistoryPanelI18nTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertTrue(stream != null, "missing baseline-keys.txt");
            final var baselineKeys = java.util.Arrays.stream(
                            new String(stream.readAllBytes(), StandardCharsets.UTF_8).split("\\R"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(java.util.stream.Collectors.toSet());
            for (final String key : requiredKeys) {
                assertTrue(baselineKeys.contains(key), "baseline-keys.txt missing key: " + key);
            }
        }
    }

    private static Properties readCatalog(final String id) throws IOException {
        final String resource = CATALOGS.get(id);
        try (InputStream stream = HistoryPanelI18nTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertTrue(stream != null, "missing catalog resource " + resource);
            final Properties properties = new Properties();
            properties.load(new StringReader(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            return properties;
        }
    }
}
