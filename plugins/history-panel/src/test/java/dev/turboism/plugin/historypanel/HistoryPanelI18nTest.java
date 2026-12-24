package dev.turboism.plugin.historypanel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.history.HistoryAction;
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
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Relation-phrase, key-parity, kana-leakage, and semantic-catalog coverage for every History Panel locale catalog. */
class HistoryPanelI18nTest {
    private static final String BASELINE_KEYS_RESOURCE = "META-INF/turboism/i18n/baseline-keys.txt";
    private static final Pattern JAPANESE_KANA_OR_ESCAPE =
            Pattern.compile("[\\u3040-\\u30FF\\uFF65-\\uFF9F]|\\\\u30[4-9a-fA-F][0-9a-fA-F]");
    private static final Pattern CATALOG_ENTRY_PATTERN =
            Pattern.compile("(?:form|object|document|new\\s+Key)\\(\\s*\"([A-Z_]+)\"\\s*,\\s*\"([A-Za-z0-9]+)\"");

    private static final Map<String, String> CATALOGS = Map.of(
            "messages", "META-INF/turboism/i18n/messages.properties",
            "en", "META-INF/turboism/i18n/messages_en.properties",
            "ja", "META-INF/turboism/i18n/messages_ja.properties",
            "ko", "META-INF/turboism/i18n/messages_ko.properties",
            "zh_Hans", "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "zh_Hant", "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final Map<String, String> TARGET_KEYS = Map.ofEntries(
            Map.entry("ART_MESH", "history.target.art-mesh"),
            Map.entry("ART_PATH", "history.target.art-path"),
            Map.entry("ART_PATH_BRUSH", "history.target.art-path-brush"),
            Map.entry("ALIAS", "history.target.alias"),
            Map.entry("SCENE", "history.target.scene"),
            Map.entry("TRACK", "history.target.track"),
            Map.entry("PARAMETER", "history.target.parameter"),
            Map.entry("PARAMETER_GROUP", "history.target.parameter-group"),
            Map.entry("PART", "history.target.part"),
            Map.entry("GLUE", "history.target.glue"),
            Map.entry("WARP_DEFORMER", "history.target.warp-deformer"),
            Map.entry("ROTATION_DEFORMER", "history.target.rotation-deformer"),
            Map.entry("DEFORMER", "history.target.deformer"),
            Map.entry("MORPH_TARGET", "history.target.morph-target"),
            Map.entry("FORM_ANIMATION", "history.target.form-animation"),
            Map.entry("TEXTURE_ATLAS", "history.target.texture-atlas"),
            Map.entry("AUTO_FACE_DEFORMER", "history.target.auto-face-deformer"),
            Map.entry("AUTO_YURE", "history.target.auto-yure"),
            Map.entry("DOCUMENT", "history.target.document"));

    private static final Map<String, String> PROPERTY_KEYS = Map.ofEntries(
            Map.entry("opacity", "history.property.opacity"),
            Map.entry("drawOrder", "history.property.draw-order"),
            Map.entry("multiplyColor", "history.property.multiply-color"),
            Map.entry("screenColor", "history.property.screen-color"),
            Map.entry("vertexPositions", "history.property.vertex-positions"),
            Map.entry("translation", "history.property.translation"),
            Map.entry("name", "history.property.name"),
            Map.entry("id", "history.property.id"),
            Map.entry("visible", "history.property.visible"),
            Map.entry("locked", "history.property.locked"),
            Map.entry("culling", "history.property.culling"),
            Map.entry("invertClippingMask", "history.property.invert-clipping-mask"),
            Map.entry("meshTopology", "history.property.mesh-topology"),
            Map.entry("keyforms", "history.property.keyforms"),
            Map.entry("labelColor", "history.property.label-color"),
            Map.entry("controlPointPositions", "history.property.control-point-positions"),
            Map.entry("divNum", "history.property.div-num"),
            Map.entry("lineAlgorithm", "history.property.line-algorithm"),
            Map.entry("lineAlignment", "history.property.line-alignment"),
            Map.entry("brushGuid", "history.property.brush-guid"),
            Map.entry("closed", "history.property.closed"),
            Map.entry("curveType", "history.property.curve-type"),
            Map.entry("drawingCurveType", "history.property.drawing-curve-type"),
            Map.entry("widthCoefficient", "history.property.width-coefficient"),
            Map.entry("referenceObjectGuid", "history.property.reference-object-guid"),
            Map.entry("useOffscreen", "history.property.use-offscreen"),
            Map.entry("colorComposition", "history.property.color-composition"),
            Map.entry("alphaComposition", "history.property.alpha-composition"),
            Map.entry("tag", "history.property.tag"),
            Map.entry("lockMarker", "history.property.lock-marker"),
            Map.entry("lockOnionSkinMarker", "history.property.lock-onion-skin-marker"),
            Map.entry("defaultParameterCurveType", "history.property.default-parameter-curve-type"),
            Map.entry("defaultPartCurveType", "history.property.default-part-curve-type"),
            Map.entry("fixAspect", "history.property.fix-aspect"),
            Map.entry("targetVersion", "history.property.target-version"),
            Map.entry("exportMotionFile", "history.property.export-motion-file"),
            Map.entry("selectStartFrame", "history.property.select-start-frame"),
            Map.entry("selectEndFrame", "history.property.select-end-frame"),
            Map.entry("selectStartRow", "history.property.select-start-row"),
            Map.entry("selectEndRow", "history.property.select-end-row"),
            Map.entry("absoluteRangeStart", "history.property.absolute-range-start"),
            Map.entry("absoluteRangeEnd", "history.property.absolute-range-end"),
            Map.entry("selectedTrack", "history.property.selected-track"),
            Map.entry("dragOn", "history.property.drag-on"),
            Map.entry("currentFramePos", "history.property.current-frame-pos"),
            Map.entry("previousFramePos", "history.property.previous-frame-pos"),
            Map.entry("start", "history.property.start"),
            Map.entry("internalOffset", "history.property.internal-offset"),
            Map.entry("duration", "history.property.duration"),
            Map.entry("editable", "history.property.editable"),
            Map.entry("mute", "history.property.mute"),
            Map.entry("guide", "history.property.guide"),
            Map.entry("formAnimation", "history.property.form-animation"),
            Map.entry("value", "history.property.value"),
            Map.entry("intensity", "history.property.intensity"),
            Map.entry("drawableA", "history.property.drawable-a"),
            Map.entry("drawableB", "history.property.drawable-b"),
            Map.entry("col", "history.property.col"),
            Map.entry("row", "history.property.row"),
            Map.entry("angle", "history.property.angle"),
            Map.entry("origin", "history.property.origin"),
            Map.entry("scale", "history.property.scale"),
            Map.entry("reflectX", "history.property.reflect-x"),
            Map.entry("reflectY", "history.property.reflect-y"),
            Map.entry("autoYureConfig", "history.property.auto-yure-config"),
            Map.entry("originalShape", "history.property.original-shape"),
            Map.entry("keyValue", "history.property.key-value"),
            Map.entry("baseParameterMap", "history.property.base-parameter-map"),
            Map.entry("frame", "history.property.frame"),
            Map.entry("frames", "history.property.frames"),
            Map.entry("atlasLayout", "history.property.atlas-layout"),
            Map.entry("sliderValue", "history.property.slider-value"),
            Map.entry("config", "history.property.config"),
            Map.entry("genericUndo", "history.property.generic-undo"),
            Map.entry("selection", "history.property.selection"));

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
    void allCatalogsCoverEveryDetailLevelAndSemanticCatalogTargetAndProperty() throws IOException {
        final Set<String> requiredKeys = new LinkedHashSet<>();
        for (final HistoryAction.DetailLevel level : HistoryAction.DetailLevel.values()) {
            requiredKeys.add("history.entry.level." + level.name().toLowerCase(Locale.ROOT));
        }
        requiredKeys.addAll(TARGET_KEYS.values());
        requiredKeys.addAll(PROPERTY_KEYS.values());

        final Path catalogSource =
                Path.of("../../runtime/src/main/java/dev/turboism/adapter/cubism/editor/history/decoder/"
                        + "SemanticHistoryOperationCatalog.java");
        if (Files.isRegularFile(catalogSource)) {
            final String content = Files.readString(catalogSource, StandardCharsets.UTF_8);
            final Matcher matcher = CATALOG_ENTRY_PATTERN.matcher(content);
            while (matcher.find()) {
                final String targetType = matcher.group(1);
                final String property = matcher.group(2);
                assertTrue(
                        TARGET_KEYS.containsKey(targetType),
                        "SemanticHistoryOperationCatalog target missing i18n mapping: " + targetType);
                assertTrue(
                        PROPERTY_KEYS.containsKey(property),
                        "SemanticHistoryOperationCatalog property missing i18n mapping: " + property);
            }
        }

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

        final Set<String> baselineKeys = readBaselineKeys();
        for (final String key : requiredKeys) {
            assertTrue(baselineKeys.contains(key), "baseline-keys.txt missing key: " + key);
        }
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
}
