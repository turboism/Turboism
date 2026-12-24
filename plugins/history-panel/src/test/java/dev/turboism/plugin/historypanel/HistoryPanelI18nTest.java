package dev.turboism.plugin.historypanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.historypanel.service.HistoryPanelService;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.test.ui.RecordingUiHost;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Relation-phrase, key-parity, kana-leakage, and {@link HistoryVocabulary} end-to-end rendering
 * coverage for every History Panel locale catalog.
 */
class HistoryPanelI18nTest {
    private static final String BASELINE_KEYS_RESOURCE = "META-INF/turboism/i18n/baseline-keys.txt";
    private static final Pattern JAPANESE_KANA_OR_ESCAPE =
            Pattern.compile("[\\u3040-\\u30FF\\uFF65-\\uFF9F]|\\\\u30[4-9a-fA-F][0-9a-fA-F]");

    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void allSixCatalogsMatchBaselineKeysExactly() throws IOException {
        final Set<String> baseline = readBaselineKeys();
        assertFalse(baseline.isEmpty(), "baseline-keys.txt must not be empty");
        for (final String id : CATALOGS.keySet()) {
            final Properties properties = readCatalog(id);
            final Set<String> actual = new TreeSet<>(properties.stringPropertyNames());
            assertEquals(baseline, actual, "catalog " + id + " drifted from baseline-keys.txt");
            for (final String key : actual) {
                assertFalse(
                        properties.getProperty(key, "").isBlank(), "catalog " + id + " has blank value for key " + key);
            }
        }
    }

    @Test
    void nonJapaneseCatalogsAndHistoryJavaSourcesContainNoHiraganaOrKatakana() throws IOException {
        for (final String id : CATALOGS.keySet()) {
            if ("ja".equals(id)) {
                continue;
            }
            final String raw = readResourceText(CATALOGS.get(id));
            assertFalse(
                    JAPANESE_KANA_OR_ESCAPE.matcher(raw).find(),
                    "non-Japanese catalog " + id + " must not contain Hiragana, Katakana, or Japanese escapes");
        }
        final List<Path> sourceRoots = List.of(
                Path.of("src/main/java"),
                Path.of("../../sdk/src/main/java/dev/turboism/sdk/cubism/history"),
                Path.of("../../runtime/src/main/java/dev/turboism/adapter/cubism/editor/history"));
        for (final Path root : sourceRoots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                for (final Path file :
                        files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    final String source = Files.readString(file, StandardCharsets.UTF_8);
                    assertFalse(
                            JAPANESE_KANA_OR_ESCAPE.matcher(source).find(),
                            "history Java source must not contain Hiragana, Katakana, or Japanese escapes: " + file);
                }
            }
        }
    }

    @Test
    void allCatalogsCoverEveryDetailLevelAndSharedHistoryVocabularyKey() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final Set<String> requiredKeys = new LinkedHashSet<>();
        for (final HistoryAction.DetailLevel level : HistoryAction.DetailLevel.values()) {
            requiredKeys.add("history.entry.level." + level.name().toLowerCase(Locale.ROOT));
        }
        requiredKeys.addAll(vocabulary.requiredI18nKeys());

        final Set<String> baseline = readBaselineKeys();
        for (final String key : requiredKeys) {
            assertTrue(baseline.contains(key), "baseline-keys.txt missing required key: " + key);
        }
        for (final String id : CATALOGS.keySet()) {
            final Properties properties = readCatalog(id);
            for (final String key : requiredKeys) {
                assertTrue(
                        properties.containsKey(key)
                                && !properties.getProperty(key).isBlank(),
                        "catalog " + id + " missing required key: " + key);
            }
            final String tier1Pattern = properties.getProperty("history.entry.fallback.swing.tier1-projected", "");
            assertTrue(
                    tier1Pattern.contains("{0}"),
                    "catalog " + id + " tier1-projected pattern must include {0} domain placeholder");
        }
    }

    @Test
    void historyPanelServiceRendersEveryVocabularyTargetPropertyAndDegradationInEveryLocale() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");
            final String genericPartial = catalog.getProperty("history.entry.fallback.partial");

            for (final HistoryVocabulary.TargetEntry targetEntry :
                    vocabulary.targets().values()) {
                final String expectedTarget = catalog.getProperty(targetEntry.i18nKey());
                final HistoryEntryDetail detail;
                if ("SWING_TIER1".equals(targetEntry.category())) {
                    detail = new HistoryEntryDetail(
                            "Swing edit",
                            HistoryAction.DetailLevel.PARTIAL,
                            HistoryOrigin.hostUnattributed(),
                            List.of(new HistoryTarget(targetEntry.type(), Optional.empty(), Optional.empty())),
                            List.of(),
                            Optional.empty(),
                            Optional.of("history.swing.tier1-projected"));
                } else {
                    detail = new HistoryEntryDetail(
                            "Add target",
                            HistoryAction.DetailLevel.FULL,
                            HistoryOrigin.hostUnattributed(),
                            List.of(new HistoryTarget(targetEntry.type(), Optional.of("id-1"), Optional.empty())),
                            List.of(new dev.turboism.sdk.cubism.history.HistoryChange(
                                    dev.turboism.sdk.cubism.history.HistoryChange.Operation.ADD,
                                    Optional.of(0),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    new dev.turboism.sdk.cubism.history.HistoryEditContext(
                                            dev.turboism.sdk.cubism.history.HistoryEditContext.Kind.OBJECT,
                                            Optional.empty(),
                                            List.of()))),
                            Optional.empty(),
                            Optional.empty());
                }
                final String rendered = service.entryActionLabel(entryOf(detail));
                assertTrue(
                        rendered.contains(expectedTarget),
                        "locale " + id + " failed to render target " + targetEntry.type() + ": " + rendered);
                assertFalse(
                        rendered.contains(targetEntry.i18nKey()),
                        "locale " + id + " leaked raw i18n key for target " + targetEntry.type() + ": " + rendered);
            }

            for (final HistoryVocabulary.PropertyEntry propEntry :
                    vocabulary.properties().values()) {
                final String expectedText = "controlPointPositions".equals(propEntry.name())
                        ? catalog.getProperty("history.entry.action.control-point-move")
                        : catalog.getProperty(propEntry.i18nKey());
                final HistoryEntryDetail detail = new HistoryEntryDetail(
                        "Property edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty())),
                        List.of(dev.turboism.sdk.cubism.history.HistoryChange.set(0, propEntry.name(), "a", "b")),
                        Optional.empty(),
                        Optional.empty());
                final String rendered = service.entryActionLabel(entryOf(detail));
                assertTrue(
                        rendered.contains(expectedText),
                        "locale " + id + " failed to render property " + propEntry.name() + ": " + rendered);
                assertNotEquals(
                        genericEdit, rendered, "locale " + id + " fell back to generic edit for " + propEntry.name());
            }

            for (final HistoryVocabulary.DegradationEntry degEntry :
                    vocabulary.degradations().values()) {
                final HistoryEntryDetail detail = degEntry.preferDomainTarget()
                        ? new HistoryEntryDetail(
                                "Swing edit",
                                HistoryAction.DetailLevel.PARTIAL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(new HistoryTarget("SWING.PHYSICS", Optional.empty(), Optional.empty())),
                                List.of(),
                                Optional.empty(),
                                Optional.of(degEntry.code()))
                        : HistoryEntryDetail.labelOnly("Degraded", HistoryOrigin.hostUnattributed(), degEntry.code());
                final String rendered = service.entryActionLabel(entryOf(detail));
                assertFalse(
                        rendered.contains(degEntry.i18nKey()),
                        "locale " + id + " leaked raw key for degradation " + degEntry.code() + ": " + rendered);
                assertFalse(
                        rendered.startsWith(genericEdit),
                        "locale " + id + " fell back to generic edit for degradation " + degEntry.code() + ": "
                                + rendered);
                assertFalse(
                        rendered.startsWith(genericPartial),
                        "locale " + id + " fell back to generic partial for degradation " + degEntry.code() + ": "
                                + rendered);
            }
        }
    }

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

    private static HistoryEntry entryOf(final HistoryEntryDetail detail) {
        return new HistoryEntry(
                0,
                detail.summary(),
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("e-0")),
                Optional.empty(),
                detail);
    }

    private static Set<String> readBaselineKeys() throws IOException {
        final Set<String> keys = new TreeSet<>();
        for (final String line : readResourceText(BASELINE_KEYS_RESOURCE).split("\\R")) {
            final String trimmed = line.strip();
            if (!trimmed.isEmpty()) {
                keys.add(trimmed);
            }
        }
        return keys;
    }

    private static Properties readCatalog(final String id) throws IOException {
        final Properties properties = new Properties();
        properties.load(new StringReader(readResourceText(CATALOGS.get(id))));
        return properties;
    }

    private static String readResourceText(final String resource) throws IOException {
        try (InputStream stream = HistoryPanelI18nTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertTrue(stream != null, "missing resource " + resource);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static final class CatalogLocalization implements PluginLocalization {
        private final Locale locale;
        private final Properties properties;

        CatalogLocalization(final Locale locale, final Properties properties) {
            this.locale = locale;
            this.properties = properties;
        }

        @Override
        public Locale locale() {
            return locale;
        }

        @Override
        public String text(final String key) {
            final String value = properties.getProperty(key);
            assertTrue(value != null && !value.isBlank(), "missing localization key: " + key);
            return value;
        }

        @Override
        public String format(final String key, final Object... arguments) {
            return new MessageFormat(text(key), locale).format(arguments);
        }

        @Override
        public boolean contains(final String key) {
            return properties.containsKey(key);
        }
    }

    private static final class EmptyHistory implements CubismHistory {
        @Override
        public HistorySnapshot snapshot() {
            return HistorySnapshot.unavailable();
        }

        @Override
        public HistoryMoveResult moveTo(
                final long expectedGeneration, final long expectedRevision, final int position) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.UNAVAILABLE, snapshot(), Optional.of("history.move.unavailable"));
        }
    }

    private static final class NoopUiHost extends RecordingUiHost {}

    private static final class NoopScheduler implements PluginTaskScheduler {
        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class NoopLogger implements PluginLogger {
        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {}

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable failure) {}
    }
}
