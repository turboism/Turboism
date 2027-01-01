package dev.turboism.plugin.physicsgifrecorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.json.Json;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

final class PhysicsGifRecorderManifestTest {

    private static final List<String> I18N_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void previewCaptureCapabilityDeclaresItsRequiredPermissionsWithoutModelWrite() throws Exception {
        final Map<String, ?> manifest = readManifest();
        final List<?> capabilities = (List<?>) manifest.get("capabilities");
        assertNotNull(capabilities, "the manifest must declare capabilities");
        assertTrue(capabilities.contains("cubism.preview.capture"), "the plugin drives the preview capture capability");

        final List<?> permissions = (List<?>) manifest.get("permissions");
        assertNotNull(permissions, "the manifest must declare permissions");
        final List<String> ids = permissions.stream()
                .map(entry -> String.valueOf(((Map<?, ?>) entry).get("id")))
                .toList();

        assertTrue(ids.contains("turboism.ui.viewport.read"), "cubism.preview.capture requires viewport read");
        assertTrue(ids.contains("turboism.process.run"), "gifsicle optimization requires process execution");
        assertFalse(ids.contains("turboism.cubism.model.write"), "recorder must not request model write permission");
    }

    @Test
    void allLocalizationBundlesMatchSortedBaselineKeys() throws Exception {
        final List<String> baseline = readBaselineKeys();
        assertFalse(baseline.isEmpty(), "baseline-keys.txt must not be empty");
        final List<String> sorted = new ArrayList<>(new TreeSet<>(baseline));
        assertEquals(sorted, baseline, "baseline-keys.txt must be sorted and free of duplicates");
        final Set<String> expectedKeys = Set.copyOf(baseline);

        for (String bundle : I18N_BUNDLES) {
            final Properties properties = new Properties();
            try (InputStream stream = PhysicsGifRecorderManifestTest.class
                            .getClassLoader()
                            .getResourceAsStream(bundle);
                    var reader = new InputStreamReader(
                            java.util.Objects.requireNonNull(stream, "missing " + bundle), StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            assertEquals(expectedKeys, properties.stringPropertyNames(), bundle + " must match baseline-keys.txt");
            for (String key : expectedKeys) {
                assertFalse(properties.getProperty(key, "").isBlank(), bundle + " has blank value for " + key);
            }
        }
    }

    private static List<String> readBaselineKeys() throws Exception {
        try (InputStream stream = PhysicsGifRecorderManifestTest.class
                        .getClassLoader()
                        .getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt");
                var reader = new BufferedReader(new InputStreamReader(
                        java.util.Objects.requireNonNull(stream, "missing baseline-keys.txt"),
                        StandardCharsets.UTF_8))) {
            return reader.lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty())
                    .toList();
        }
    }

    private static Map<String, ?> readManifest() throws Exception {
        try (InputStream stream = PhysicsGifRecorderManifestTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/plugin.json")) {
            assertNotNull(stream, "missing plugin.json");
            return Json.parseObject(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
