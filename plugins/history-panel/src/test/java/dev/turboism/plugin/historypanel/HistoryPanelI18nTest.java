package dev.turboism.plugin.historypanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.historypanel.service.HistoryPanelService;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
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

    @Test
    void namedMultiChangeFullEntryRendersConciseSemanticActionAndCountInEveryLocale() throws IOException {
        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final HistoryEntryDetail detail = new HistoryEntryDetail(
                    "Multi property edit",
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-face"), Optional.of("FaceMesh"))),
                    List.of(
                            HistoryChange.set(0, "opacity", "0.5", "1.0"),
                            HistoryChange.set(0, "drawOrder", "500", "510")),
                    Optional.empty(),
                    Optional.empty());

            final String rendered = service.entryActionLabel(entryOf(detail));
            final String expectedAction =
                    localization.format("history.entry.action.set", catalog.getProperty("history.property.opacity"));
            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");

            assertTrue(rendered.contains("FaceMesh"), "locale " + id + " missing target name: " + rendered);
            assertEquals(
                    1,
                    rendered.split("FaceMesh", -1).length - 1,
                    "locale " + id + " duplicated target name: " + rendered);
            assertTrue(
                    rendered.contains(expectedAction),
                    "locale " + id + " missing semantic action '" + expectedAction + "': " + rendered);
            assertTrue(rendered.endsWith(" +1"), "locale " + id + " missing +1 suffix: " + rendered);
            assertFalse(rendered.contains(genericEdit), "locale " + id + " fell back to generic edit: " + rendered);
        }
    }

    @Test
    void artMeshKeyformPositionsBatchRendersLocalizedVertexActionInEveryLocale() throws IOException {
        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final HistoryChange partialBatchChange = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("keyformPositionsBatch"),
                    Optional.empty(),
                    Optional.empty());
            final HistoryEntryDetail partialDetail = new HistoryEntryDetail(
                    "Set ArtMesh keyform positions",
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.turboism("runtime.editor-model", "cubism.art-mesh.keyforms.set-positions"),
                    List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-hair"), Optional.of("HairMesh"))),
                    List.of(partialBatchChange),
                    Optional.empty(),
                    Optional.of("history.capture.before-unavailable"));
            final HistoryEntryDetail fullDetail = new HistoryEntryDetail(
                    "Set ArtMesh keyform positions",
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.turboism("runtime.editor-model", "cubism.art-mesh.keyforms.set-positions"),
                    List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-hair"), Optional.of("HairMesh"))),
                    List.of(HistoryChange.set(0, "keyformPositionsBatch", "2 keyforms", "2 keyforms")),
                    Optional.empty(),
                    Optional.empty());

            final String expectedIcon = catalog.getProperty("history.icon.art-mesh");
            final String expectedAction = catalog.getProperty("history.entry.action.vertex-move");
            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");
            final String genericPartial = catalog.getProperty("history.entry.fallback.partial");

            for (final HistoryEntryDetail detail : List.of(partialDetail, fullDetail)) {
                final String rendered = service.entryActionLabel(entryOf(detail));
                assertTrue(rendered.contains(expectedIcon), "locale " + id + " missing ArtMesh icon: " + rendered);
                assertTrue(rendered.contains("HairMesh"), "locale " + id + " missing ArtMesh name: " + rendered);
                assertTrue(
                        rendered.contains(expectedAction), "locale " + id + " missing vertex move action: " + rendered);
                assertFalse(rendered.contains(genericEdit), "locale " + id + " fell back to generic edit: " + rendered);
                assertFalse(
                        rendered.contains(genericPartial),
                        "locale " + id + " fell back to generic partial: " + rendered);
            }
        }
    }

    @Test
    void toggleActionUsesLocalizedPanelTitleInEveryLocale() throws IOException {
        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final LocalizedPluginContext context = new LocalizedPluginContext(localization);
            final HistoryPanelPlugin plugin = new HistoryPanelPlugin();

            plugin.init(context);
            plugin.enable();

            final var action =
                    context.actions().find(HistoryPanelPlugin.TOGGLE_ACTION_ID).orElseThrow();
            assertEquals(
                    catalog.getProperty("history.panel.title"),
                    action.label(),
                    "locale " + id + " toggle action label must match history.panel.title");
            plugin.disable();
        }
    }

    @Test
    void allDeclaredValueTokensAndSubEditorDomainsRenderCleanlyInEveryLocale() throws IOException {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final List<String> sampleTokens = new java.util.ArrayList<>(List.of(
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeValueToken("PRESENT"),
                HistoryVocabulary.encodeValueToken("UNKNOWN"),
                HistoryVocabulary.encodeValueToken("UNSET"),
                HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_NONE"),
                HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE"),
                HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE_ID", "img-1"),
                HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_ATLAS_ID", "atlas-1"),
                HistoryVocabulary.encodeValueToken("PARAMETER_KEYS_SUMMARY", "64", "-30.0", "30.0"),
                HistoryVocabulary.encodeValueToken(
                        "PARAMETER_BINDING_KEYS",
                        "ParamAngleX",
                        HistoryVocabulary.encodeValueToken("PARAMETER_KEYS_SUMMARY", "64", "-30.0", "30.0")),
                HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "128", "64"),
                HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3"),
                HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "5"),
                HistoryVocabulary.encodeValueToken("TEXTURE_COUNT", "2"),
                HistoryVocabulary.encodeValueToken("REVERSED", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "4")),
                HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME",
                        "12",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_LOCAL"),
                        "2"),
                HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "24",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                        "1",
                        "k1"),
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "2", "3", "4"),
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_ENABLED", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_SYNC", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ROOT", HistoryVocabulary.encodeValueToken("ENUM_YURE_ROOT_DIR_TOP")),
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_FLIP", HistoryVocabulary.encodeBoolean(true))),
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_PARAM", "ParamHair"),
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", "2"),
                        HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", "1")),
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AVAILABLE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AUTO_REFRESH", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_METHOD",
                                HistoryVocabulary.encodeValueToken("ENUM_ORIGINAL_SHAPE_METHOD_DEFORMER_CREATED")),
                        HistoryVocabulary.encodeValueToken("ORIGINAL_SHAPE_POSITIONS", "8")),
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "LABEL_COLOR_TYPE", HistoryVocabulary.encodeValueToken("ENUM_LABEL_COLOR_BLUE")),
                        HistoryVocabulary.encodeValueToken(
                                "TEXTURE_INPUT_SUMMARY",
                                HistoryVocabulary.encodeValueToken("ENUM_TEXTURE_STATE_TEXTURE_ATLAS"),
                                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_MULTIPLY"),
                                "2")),
                HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-1.0", "0.0", "1.0"),
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_DURATION", HistoryVocabulary.encodeValueToken("UNKNOWN")),
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_START", HistoryVocabulary.encodeValueToken("UNKNOWN")),
                        HistoryVocabulary.encodeValueToken("MOVIE_LOOP", HistoryVocabulary.encodeValueToken("UNKNOWN")),
                        HistoryVocabulary.encodeValueToken(
                                "MOVIE_WORK_SPACE", HistoryVocabulary.encodeValueToken("UNKNOWN"), "300"))));
        for (final HistoryVocabulary.ValueTokenEntry entry :
                vocabulary.valueTokens().values()) {
            if (entry.arity() == 0
                    && (entry.name().startsWith("ENUM_") || entry.name().startsWith("PAINT_"))) {
                sampleTokens.add(HistoryVocabulary.encodeValueToken(entry.name()));
            }
        }
        final List<String> domainSummaryParts = new java.util.ArrayList<>();
        for (final HistoryVocabulary.ValueTokenEntry entry :
                vocabulary.valueTokens().values()) {
            if (!entry.name().startsWith("DOMAIN_")) {
                continue;
            }
            sampleTokens.add(HistoryVocabulary.encodeValueToken(entry.name(), "42"));
            sampleTokens.add(HistoryVocabulary.encodeValueToken(entry.name(), HistoryVocabulary.encodeBoolean(true)));
            sampleTokens.add(HistoryVocabulary.encodeValueToken(
                    entry.name(), HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")));
            sampleTokens.add(HistoryVocabulary.encodeValueToken(
                    entry.name(), HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "2")));
            domainSummaryParts.add(
                    HistoryVocabulary.encodeValueToken(entry.name(), HistoryVocabulary.encodeBoolean(false)));
        }
        assertFalse(domainSummaryParts.isEmpty(), "expected declared DOMAIN_* value tokens");
        for (int index = 0; index < domainSummaryParts.size(); index += 3) {
            final int end = Math.min(index + 3, domainSummaryParts.size());
            sampleTokens.add(
                    HistoryVocabulary.encodeValueToken("SUMMARY_LIST", domainSummaryParts.subList(index, end)));
        }
        sampleTokens.add(HistoryVocabulary.encodeValueToken(
                "LAYER_REF_SUMMARY",
                "0.5",
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false),
                "[1.0,0.0,0.0;0.0,1.0,0.0]"));
        final List<String> bannedTokens = List.of(
                "@hv:",
                "reversed(",
                "image[",
                "items[",
                "entries[",
                "textures[",
                "frame=",
                "globalObjects=",
                "sync=",
                "allFrames",
                "size=",
                "len=");

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            for (final String encoded : sampleTokens) {
                final HistoryEntryDetail detail = new HistoryEntryDetail(
                        "Value edit",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(new HistoryTarget("AUTO_YURE", Optional.of("ay-1"), Optional.of("Sway"))),
                        List.of(HistoryChange.set(
                                0, "autoYureConfig", HistoryVocabulary.encodeBoolean(false), encoded)),
                        Optional.empty(),
                        Optional.empty());
                final String rendered = service.entryActionLabel(entryOf(detail));
                for (final String banned : bannedTokens) {
                    assertFalse(rendered.contains(banned), "locale " + id + " leaked '" + banned + "' in: " + rendered);
                }
                assertFalse(
                        rendered.contains("true") || rendered.contains("false"),
                        "locale " + id + " leaked raw boolean in: " + rendered);
                assertFalse(
                        rendered.contains("history.value."), "locale " + id + " leaked raw i18n key in: " + rendered);
            }

            for (final HistoryVocabulary.SubEditorDomainEntry domainEntry :
                    vocabulary.subEditorDomains().values()) {
                final String expectedDomain = catalog.getProperty(domainEntry.i18nKey());
                assertTrue(
                        expectedDomain != null && !expectedDomain.isBlank(),
                        "locale " + id + " missing domain translation for " + domainEntry.domain());
                assertFalse(
                        expectedDomain.contains("history."),
                        "locale " + id + " leaked key for domain " + domainEntry.domain());
            }
        }
    }

    @Test
    void authoringAdapterHistoryEntriesRenderLocalizedWithoutFallbackInEveryLocale() throws IOException {
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEntryDetail warpCreate = new HistoryEntryDetail(
                "Create Warp Deformer HeadWarp",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.warp-deformer.create"),
                List.of(new HistoryTarget("WARP_DEFORMER", Optional.of("WarpA"), Optional.of("HeadWarp"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("WarpA"),
                        objectContext)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail rotationCreate = new HistoryEntryDetail(
                "Create Rotation Deformer NeckRot",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.rotation-deformer.create"),
                List.of(new HistoryTarget("ROTATION_DEFORMER", Optional.of("RotA"), Optional.of("NeckRot"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("RotA"),
                        objectContext)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail paramBinding = new HistoryEntryDetail(
                "Bind parameter",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.parameter.binding.bind"),
                List.of(new HistoryTarget("ART_MESH", Optional.of("MeshA"), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("parameterBinding"),
                        Optional.of(HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", "ParamAngleX", "[]")),
                        Optional.of(HistoryVocabulary.encodeValueToken(
                                "PARAMETER_BINDING_KEYS",
                                "ParamAngleX",
                                HistoryVocabulary.encodeValueToken("PARAMETER_KEYS_SUMMARY", "64", "-30.0", "30.0"))),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.binding-forms-unrecorded"));
        final HistoryEntryDetail textureRebind = new HistoryEntryDetail(
                "Rebind texture input",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.texture.rebind"),
                List.of(new HistoryTarget("ART_MESH", Optional.of("MeshA"), Optional.of("FaceMesh"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("textureInput"),
                        Optional.of(HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE_ID", "img-1")),
                        Optional.of(HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_ATLAS_ID", "atlas-2")),
                        objectContext)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail glueUnsetName = new HistoryEntryDetail(
                "Set Glue Name",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("runtime.editor-model", "cubism.glue.name.set"),
                List.of(new HistoryTarget("GLUE", Optional.of("GlueA"), Optional.of("GlueA"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("name"),
                        Optional.of(HistoryVocabulary.encodeValueToken("UNSET")),
                        Optional.of("SeamA"),
                        objectContext)),
                Optional.empty(),
                Optional.empty());

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");
            final String genericPartial = catalog.getProperty("history.entry.fallback.partial");

            final String warpRendered = service.entryActionLabel(entryOf(warpCreate));
            assertTrue(warpRendered.contains(catalog.getProperty("history.icon.warp-deformer")), warpRendered);
            assertTrue(warpRendered.contains("HeadWarp"), warpRendered);
            assertTrue(warpRendered.contains(catalog.getProperty("history.entry.action.add")), warpRendered);
            assertFalse(warpRendered.contains(genericEdit), warpRendered);

            final String rotRendered = service.entryActionLabel(entryOf(rotationCreate));
            assertTrue(rotRendered.contains(catalog.getProperty("history.icon.rotation-deformer")), rotRendered);
            assertTrue(rotRendered.contains("NeckRot"), rotRendered);
            assertTrue(rotRendered.contains(catalog.getProperty("history.entry.action.add")), rotRendered);
            assertFalse(rotRendered.contains(genericEdit), rotRendered);

            final String bindingRendered = service.entryActionLabel(entryOf(paramBinding));
            assertTrue(
                    bindingRendered.contains(catalog.getProperty("history.property.parameter-binding")),
                    bindingRendered);
            assertTrue(bindingRendered.contains("ParamAngleX"), bindingRendered);
            assertTrue(bindingRendered.contains("64"), bindingRendered);
            assertFalse(bindingRendered.contains("@hv:"), bindingRendered);
            assertFalse(bindingRendered.contains(genericPartial), bindingRendered);
            assertFalse(bindingRendered.contains("keys; first="), bindingRendered);

            final String textureRendered = service.entryActionLabel(entryOf(textureRebind));
            assertTrue(
                    textureRendered.contains(catalog.getProperty("history.property.texture-input")), textureRendered);
            assertTrue(textureRendered.contains("img-1"), textureRendered);
            assertTrue(textureRendered.contains("atlas-2"), textureRendered);
            assertFalse(textureRendered.contains("@hv:"), textureRendered);
            assertFalse(textureRendered.contains("model-image:"), textureRendered);
            assertFalse(textureRendered.contains("texture-atlas:"), textureRendered);

            final String glueRendered = service.entryActionLabel(entryOf(glueUnsetName));
            assertTrue(glueRendered.contains(catalog.getProperty("history.value.unset")), glueRendered);
            assertTrue(glueRendered.contains("SeamA"), glueRendered);
            assertFalse(glueRendered.contains("<unset>"), glueRendered);
            assertFalse(glueRendered.contains("@hv:"), glueRendered);
        }
    }

    @Test
    void rendersUnnamedSetWithoutAfterInEveryLocaleWithoutFallbackOrTokenLeak() throws IOException {
        final dev.turboism.sdk.cubism.history.HistoryEditContext objectContext =
                new dev.turboism.sdk.cubism.history.HistoryEditContext(
                        dev.turboism.sdk.cubism.history.HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEntryDetail beforeOnlyPlain = new HistoryEntryDetail(
                "Before-only plain",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("opacity"),
                        Optional.of("0.5"),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.post-state-unavailable"));
        final HistoryEntryDetail beforeOnlyEncoded = new HistoryEntryDetail(
                "Before-only encoded",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("visible"),
                        Optional.of(HistoryVocabulary.encodeBoolean(false)),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.post-state-unavailable"));
        final HistoryEntryDetail bothEmpty = new HistoryEntryDetail(
                "Both empty",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("DOCUMENT", Optional.empty(), Optional.empty())),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("selection"),
                        Optional.empty(),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.post-state-unavailable"));

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");
            final String genericPartial = catalog.getProperty("history.entry.fallback.partial");
            final String postStateUnavailable = catalog.getProperty("history.entry.fallback.post-state-unavailable");
            final String artMeshLabel = catalog.getProperty("history.target.art-mesh");
            final String documentLabel = catalog.getProperty("history.target.document");
            final String opacityLabel = catalog.getProperty("history.property.opacity");
            final String visibleLabel = catalog.getProperty("history.property.visible");
            final String selectionLabel = catalog.getProperty("history.property.selection");
            final String falseLabel = catalog.getProperty("history.value.boolean.false");

            final String renderedPlain = service.entryActionLabel(entryOf(beforeOnlyPlain));
            assertTrue(renderedPlain.contains(artMeshLabel), "locale " + id + " missing target: " + renderedPlain);
            assertTrue(renderedPlain.contains(opacityLabel), "locale " + id + " missing property: " + renderedPlain);
            assertTrue(renderedPlain.contains("0.5"), "locale " + id + " missing before value: " + renderedPlain);
            assertFalse(renderedPlain.contains(genericEdit), "locale " + id + " fell back to edit: " + renderedPlain);
            assertFalse(
                    renderedPlain.contains(genericPartial), "locale " + id + " fell back to partial: " + renderedPlain);
            assertFalse(
                    renderedPlain.contains(postStateUnavailable),
                    "locale " + id + " fell back to post-state-unavailable: " + renderedPlain);
            assertFalse(renderedPlain.contains("history.entry."), "locale " + id + " leaked raw key: " + renderedPlain);

            final String renderedEncoded = service.entryActionLabel(entryOf(beforeOnlyEncoded));
            assertTrue(renderedEncoded.contains(artMeshLabel), "locale " + id + " missing target: " + renderedEncoded);
            assertTrue(
                    renderedEncoded.contains(visibleLabel), "locale " + id + " missing property: " + renderedEncoded);
            assertTrue(
                    renderedEncoded.contains(falseLabel),
                    "locale " + id + " missing localized before value: " + renderedEncoded);
            assertFalse(renderedEncoded.contains("@hv:"), "locale " + id + " leaked @hv: token: " + renderedEncoded);
            assertFalse(
                    renderedEncoded.contains("history.entry."), "locale " + id + " leaked raw key: " + renderedEncoded);
            assertFalse(
                    renderedEncoded.contains(genericEdit), "locale " + id + " fell back to edit: " + renderedEncoded);

            final String renderedEmpty = service.entryActionLabel(entryOf(bothEmpty));
            assertTrue(renderedEmpty.contains(documentLabel), "locale " + id + " missing target: " + renderedEmpty);
            assertTrue(renderedEmpty.contains(selectionLabel), "locale " + id + " missing property: " + renderedEmpty);
            assertFalse(renderedEmpty.contains(genericEdit), "locale " + id + " fell back to edit: " + renderedEmpty);
            assertFalse(
                    renderedEmpty.contains(genericPartial), "locale " + id + " fell back to partial: " + renderedEmpty);
            assertFalse(
                    renderedEmpty.contains(postStateUnavailable),
                    "locale " + id + " fell back to post-state-unavailable: " + renderedEmpty);
            assertFalse(renderedEmpty.contains("history.entry."), "locale " + id + " leaked raw key: " + renderedEmpty);
        }
    }

    @Test
    void artPathPartMembershipRendersParentIconAndLocalizedRelationInEveryLocale() throws IOException {
        final HistoryTarget artPath = new HistoryTarget("ART_PATH", Optional.of("art-path-1"), Optional.of("Outline"));
        final HistoryTarget oldPart = new HistoryTarget("PART", Optional.of("part-old"), Optional.of("OldPart"));
        final HistoryTarget newPart = new HistoryTarget("PART", Optional.of("part-new"), Optional.of("NewPart"));
        final HistoryRelationChange.Endpoint oldEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(oldPart));
        final HistoryRelationChange.Endpoint newEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(newPart));
        final HistoryRelationChange.Endpoint rootEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());

        final HistoryEntryDetail reparent = relationDetail(artPath, oldEndpoint, newEndpoint);
        final HistoryEntryDetail join = relationDetail(artPath, rootEndpoint, newEndpoint);
        final HistoryEntryDetail detach = relationDetail(artPath, oldEndpoint, rootEndpoint);

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String partIcon = catalog.getProperty("history.icon.part");
            final String genericEdit = catalog.getProperty("history.entry.fallback.edit");
            final String genericPartial = catalog.getProperty("history.entry.fallback.partial");
            final String particle = "ko".equals(locale.getLanguage()) ? "를" : "";
            final String expectedJoin = "Outline"
                    + catalog.getProperty("history.relation.part-membership.join")
                            .replace("{0}", particle)
                            .replace("{1}", partIcon + " NewPart");
            final String expectedDetach = "Outline"
                    + catalog.getProperty("history.relation.part-membership.detach")
                            .replace("{0}", particle)
                            .replace("{1}", partIcon + " OldPart");

            final String renderedReparent = service.entryActionLabel(entryOf(reparent));
            final String renderedJoin = service.entryActionLabel(entryOf(join));
            final String renderedDetach = service.entryActionLabel(entryOf(detach));

            assertEquals(expectedJoin, renderedReparent, "locale " + id + " reparent mismatch");
            assertEquals(expectedJoin, renderedJoin, "locale " + id + " join mismatch");
            assertEquals(expectedDetach, renderedDetach, "locale " + id + " detach mismatch");
            for (final String rendered : List.of(renderedReparent, renderedJoin, renderedDetach)) {
                assertTrue(rendered.contains(partIcon), "locale " + id + " missing parent Part icon: " + rendered);
                assertFalse(rendered.contains(genericEdit), "locale " + id + " fell back to generic edit: " + rendered);
                assertFalse(
                        rendered.contains(genericPartial),
                        "locale " + id + " fell back to generic partial: " + rendered);
                assertFalse(rendered.contains("ART_PATH"), "locale " + id + " leaked raw ART_PATH type: " + rendered);
                assertFalse(rendered.contains("history."), "locale " + id + " leaked raw i18n key: " + rendered);
            }
        }
    }

    @Test
    void rendersNamedBeforeOnlySetInEveryLocaleWithoutFallbackOrTokenLeak() throws IOException {
        final HistoryTarget namedMesh = new HistoryTarget("ART_MESH", Optional.of("mesh-1"), Optional.of("FaceMesh"));
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEntryDetail plainBeforeOnly = new HistoryEntryDetail(
                "Named before-only plain",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(namedMesh),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("opacity"),
                        Optional.of("0.5"),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.post-state-unavailable"));
        final HistoryEntryDetail encodedBeforeOnly = new HistoryEntryDetail(
                "Named before-only encoded",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(namedMesh),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("visible"),
                        Optional.of(HistoryVocabulary.encodeBoolean(false)),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.detail.post-state-unavailable"));

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String opacityLabel = catalog.getProperty("history.property.opacity");
            final String visibleLabel = catalog.getProperty("history.property.visible");
            final String falseLabel = catalog.getProperty("history.value.boolean.false");
            final String expectedPlainAction =
                    localization.format("history.entry.action.set-before", opacityLabel, "0.5");
            final String expectedEncodedAction =
                    localization.format("history.entry.action.set-before", visibleLabel, falseLabel);

            final String renderedPlain = service.entryActionLabel(entryOf(plainBeforeOnly));
            assertTrue(renderedPlain.contains("FaceMesh"), "locale " + id + " missing name: " + renderedPlain);
            assertTrue(
                    renderedPlain.contains(expectedPlainAction),
                    "locale " + id + " missing set-before action '" + expectedPlainAction + "': " + renderedPlain);
            assertFalse(renderedPlain.contains("history.entry."), "locale " + id + " leaked raw key: " + renderedPlain);

            final String renderedEncoded = service.entryActionLabel(entryOf(encodedBeforeOnly));
            assertTrue(renderedEncoded.contains("FaceMesh"), "locale " + id + " missing name: " + renderedEncoded);
            assertTrue(
                    renderedEncoded.contains(expectedEncodedAction),
                    "locale " + id + " missing encoded set-before action '" + expectedEncodedAction + "': "
                            + renderedEncoded);
            assertFalse(renderedEncoded.contains("@hv:"), "locale " + id + " leaked @hv: token: " + renderedEncoded);
            assertFalse(
                    renderedEncoded.contains("history.entry."), "locale " + id + " leaked raw key: " + renderedEncoded);
        }
    }

    @Test
    void rendersGroupedMultiTargetRelationsInEveryLocaleWithoutGenericMove() throws IOException {
        final HistoryTarget meshA = new HistoryTarget("ART_MESH", Optional.of("mesh-a"), Optional.of("Face"));
        final HistoryTarget meshB = new HistoryTarget("ART_MESH", Optional.of("mesh-b"), Optional.of("Hair"));
        final HistoryTarget targetPart = new HistoryTarget("PART", Optional.of("part-head"), Optional.of("Head"));
        final HistoryTarget targetWarp =
                new HistoryTarget("WARP_DEFORMER", Optional.of("warp-root"), Optional.of("RootWarp"));
        final HistoryRelationChange.Endpoint rootEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());
        final HistoryRelationChange.Endpoint partEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(targetPart));
        final HistoryRelationChange.Endpoint warpEndpoint =
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(targetWarp));

        final HistoryEntryDetail partGroup = new HistoryEntryDetail(
                "Batch move to part",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new dev.turboism.sdk.cubism.history.HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(
                                relationDetail(meshA, rootEndpoint, partEndpoint),
                                relationDetail(meshB, rootEndpoint, partEndpoint)),
                        false)),
                Optional.empty());
        final HistoryEntryDetail warpGroup = new HistoryEntryDetail(
                "Batch reparent warp",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new dev.turboism.sdk.cubism.history.HistoryGroup(
                        Optional.empty(),
                        2,
                        List.of(
                                deformerRelationDetail(meshA, rootEndpoint, warpEndpoint),
                                deformerRelationDetail(meshB, rootEndpoint, warpEndpoint)),
                        false)),
                Optional.empty());

        for (final String id : CATALOGS.keySet()) {
            final Properties catalog = readCatalog(id);
            final Locale locale = "messages".equals(id) ? Locale.ENGLISH : Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String meshIcon = catalog.getProperty("history.icon.art-mesh");
            final String partIcon = catalog.getProperty("history.icon.part");
            final String warpIcon = catalog.getProperty("history.icon.warp-deformer");
            final String moveAction = catalog.getProperty("history.entry.action.move");

            final String renderedPart = service.entryActionLabel(entryOf(partGroup));
            assertTrue(renderedPart.contains(meshIcon), "locale " + id + " missing mesh icon: " + renderedPart);
            assertTrue(renderedPart.contains("Face, Hair"), "locale " + id + " missing child names: " + renderedPart);
            assertTrue(renderedPart.contains(partIcon), "locale " + id + " missing part icon: " + renderedPart);
            assertTrue(renderedPart.contains("Head"), "locale " + id + " missing part name: " + renderedPart);
            assertFalse(renderedPart.endsWith(" " + moveAction), "locale " + id + " degraded to Move: " + renderedPart);
            assertFalse(renderedPart.contains("history."), "locale " + id + " leaked raw key: " + renderedPart);

            final String renderedWarp = service.entryActionLabel(entryOf(warpGroup));
            assertTrue(renderedWarp.contains(meshIcon), "locale " + id + " missing mesh icon: " + renderedWarp);
            assertTrue(renderedWarp.contains("Face, Hair"), "locale " + id + " missing child names: " + renderedWarp);
            assertTrue(renderedWarp.contains(warpIcon), "locale " + id + " missing warp icon: " + renderedWarp);
            assertTrue(renderedWarp.contains("RootWarp"), "locale " + id + " missing warp name: " + renderedWarp);
            assertFalse(renderedWarp.endsWith(" " + moveAction), "locale " + id + " degraded to Move: " + renderedWarp);
            assertFalse(renderedWarp.contains("history."), "locale " + id + " leaked raw key: " + renderedWarp);
        }
    }

    @Test
    void rendersUnsetNameTransitionsInEnglishAndSimplifiedChinese() throws IOException {
        final String unsetToken = HistoryVocabulary.encodeValueToken("UNSET");
        final HistoryTarget partTarget = new HistoryTarget("PART", Optional.of("Part1"), Optional.of("NewName"));
        final HistoryTarget clearedTarget = new HistoryTarget("PART", Optional.of("Part1"), Optional.empty());
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

        final HistoryEntryDetail namedFromUnset = new HistoryEntryDetail(
                "Rename Part",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(partTarget),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("name"),
                        Optional.of(unsetToken),
                        Optional.of("NewName"),
                        objectContext)),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail clearedToUnset = new HistoryEntryDetail(
                "Clear Part Name",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(clearedTarget),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("name"),
                        Optional.of("OldName"),
                        Optional.of(unsetToken),
                        objectContext)),
                Optional.empty(),
                Optional.empty());

        for (final Map.Entry<String, String> localeCase :
                Map.of("en", "Unset", "zh_Hans", "\u672a\u8bbe\u7f6e").entrySet()) {
            final String id = localeCase.getKey();
            final String expectedUnset = localeCase.getValue();
            final Properties catalog = readCatalog(id);
            final Locale locale = Locale.forLanguageTag(id.replace('_', '-'));
            final PluginLocalization localization = new CatalogLocalization(locale, catalog);
            final HistoryPanelService service = new HistoryPanelService(
                    new EmptyHistory(), new NoopUiHost(), new NoopScheduler(), new NoopLogger(), localization);

            final String setActionLabel = service.entryActionLabel(entryOf(namedFromUnset));
            assertTrue(
                    setActionLabel.contains(expectedUnset) && setActionLabel.contains("NewName"),
                    "locale " + id + " failed to render UNSET -> NewName: " + setActionLabel);
            assertFalse(setActionLabel.contains(unsetToken), "locale " + id + " leaked raw token: " + setActionLabel);

            final String clearActionLabel = service.entryActionLabel(entryOf(clearedToUnset));
            assertTrue(
                    clearActionLabel.contains("OldName") && clearActionLabel.contains(expectedUnset),
                    "locale " + id + " failed to render OldName -> UNSET: " + clearActionLabel);
            assertFalse(
                    clearActionLabel.contains(unsetToken), "locale " + id + " leaked raw token: " + clearActionLabel);
        }
    }

    private static HistoryEntryDetail deformerRelationDetail(
            final HistoryTarget child,
            final HistoryRelationChange.Endpoint before,
            final HistoryRelationChange.Endpoint after) {
        final HistoryRelationChange relation =
                new HistoryRelationChange(HistoryRelationChange.Kind.DEFORMER_PARENT, before, after);
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));
        return new HistoryEntryDetail(
                "Reparent deformer",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(child),
                List.of(change),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail relationDetail(
            final HistoryTarget child,
            final HistoryRelationChange.Endpoint before,
            final HistoryRelationChange.Endpoint after) {
        final HistoryRelationChange relation =
                new HistoryRelationChange(HistoryRelationChange.Kind.PART_MEMBERSHIP, before, after);
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));
        return new HistoryEntryDetail(
                "Move ArtPath part",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(child),
                List.of(change),
                Optional.empty(),
                Optional.empty());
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

    private static final class LocalizedPluginContext extends FakePluginContext {
        private final RecordingUiHost uiHost = new RecordingUiHost();
        private final DisposableScope scope = new DisposableScope();
        private final RecordingActionRegistry actionRegistry = new RecordingActionRegistry();

        LocalizedPluginContext(final PluginLocalization localization) {
            super(FakePluginContext.builder().localization(localization));
        }

        @Override
        public RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actionRegistry;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public PluginServiceDirectory services() {
            return PluginServices.builder()
                    .supply(UiHostCapabilityService.class, () -> uiHost)
                    .fallback(PluginServices.of(this))
                    .build();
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
