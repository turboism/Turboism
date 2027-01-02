package dev.turboism.config.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.OptimizationSettingsFileService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class OptimizationPresetTest {

    private static final List<String> BUNDLES = List.of(
            "messages.properties",
            "messages_en.properties",
            "messages_ja.properties",
            "messages_ko.properties",
            "messages_zh_Hans.properties",
            "messages_zh_Hant.properties");

    @TempDir
    Path home;

    @Test
    void balancedMatchesCatalogDefaultEnabledSetAndExcludesDefaultOffOptimizations() {
        final int persistedCount = OptimizationCatalog.persisted().size();
        final Map<String, Boolean> balanced = OptimizationPreset.BALANCED.flags();
        assertEquals(persistedCount, balanced.size());
        assertEquals(
                OptimizationCatalog.defaultEnabled().size(),
                balanced.values().stream().filter(Boolean::booleanValue).count());
        for (final Optimization optimization : OptimizationCatalog.persisted()) {
            final boolean expected = OptimizationCatalog.isDefaultEnabled(optimization);
            assertEquals(expected, balanced.get(optimization.key()), optimization.key());
        }

        final Map<String, Boolean> off = OptimizationPreset.OFF.flags();
        assertEquals(persistedCount, off.size());
        assertTrue(off.values().stream().noneMatch(Boolean::booleanValue));

        final Map<String, Boolean> heavy = OptimizationPreset.HEAVY_EDITING.flags();
        assertEquals(persistedCount, heavy.size());
        final java.util.Set<Optimization> expectedHeavyOff = java.util.Set.of(
                OptimizationCatalog.UNIFORM_LOCATION_CACHE,
                OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION,
                OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE,
                OptimizationCatalog.IMAGE_ARCHIVE_REUSE);
        for (final Optimization optimization : OptimizationCatalog.persisted()) {
            assertEquals(
                    !expectedHeavyOff.contains(optimization),
                    heavy.get(optimization.key()),
                    "HEAVY_EDITING flag for " + optimization.key());
        }
        assertTrue(heavy.get(OptimizationCatalog.UPLOAD_ELISION.key()));
        assertTrue(heavy.get(OptimizationCatalog.MODEL_OPEN_ACCELERATION.key()));
        assertTrue(heavy.get(OptimizationCatalog.RUNTIME_EXPORT_ACCELERATION.key()));
    }

    @Test
    void detectsOffBalancedHeavyEditingAndFallsBackToCustomOnAnySingleFlagDeviation() {
        assertEquals(OptimizationPreset.OFF, OptimizationPreset.detect(OptimizationPreset.OFF.flags()));
        assertEquals(OptimizationPreset.BALANCED, OptimizationPreset.detect(OptimizationPreset.BALANCED.flags()));
        assertEquals(
                OptimizationPreset.HEAVY_EDITING, OptimizationPreset.detect(OptimizationPreset.HEAVY_EDITING.flags()));

        for (final Optimization optimization : OptimizationCatalog.persisted()) {
            final Map<String, Boolean> mutatedBalanced = new LinkedHashMap<>(OptimizationPreset.BALANCED.flags());
            mutatedBalanced.put(optimization.key(), !mutatedBalanced.get(optimization.key()));
            assertEquals(
                    OptimizationPreset.CUSTOM,
                    OptimizationPreset.detect(mutatedBalanced),
                    "Flipping " + optimization.key() + " from BALANCED must resolve to CUSTOM");

            final Map<String, Boolean> mutatedHeavy = new LinkedHashMap<>(OptimizationPreset.HEAVY_EDITING.flags());
            mutatedHeavy.put(optimization.key(), !mutatedHeavy.get(optimization.key()));
            assertEquals(
                    OptimizationPreset.CUSTOM,
                    OptimizationPreset.detect(mutatedHeavy),
                    "Flipping " + optimization.key() + " from HEAVY_EDITING must resolve to CUSTOM");
        }
    }

    @Test
    void customPresetRefusesFixedFlagMaterializationAndLookupRejectsUnknownValues() {
        assertFalse(OptimizationPreset.CUSTOM.appliesFlags());
        assertEquals(Optional.empty(), OptimizationPreset.CUSTOM.targetFlag(OptimizationCatalog.MODEL_UPDATE_SKIP));
        assertThrows(IllegalStateException.class, OptimizationPreset.CUSTOM::flags);
        assertThrows(
                IllegalStateException.class,
                () -> OptimizationPreset.CUSTOM.apply(
                        dev.turboism.internal.core.OptimizationSettingsService.unavailable()));
        assertThrows(IllegalArgumentException.class, () -> OptimizationPreset.fromConfigValue("unknown"));
        assertThrows(IllegalArgumentException.class, () -> OptimizationPreset.fromConfigValue(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> OptimizationPreset.BALANCED.targetFlag(OptimizationCatalog.SORTING_INFO_CACHE));
    }

    @Test
    void appliesPresetsThroughFileServiceWithoutSchemaChanges() throws Exception {
        try (OptimizationSettingsFileService service = new OptimizationSettingsFileService(home)) {
            assertEquals(OptimizationPreset.BALANCED, OptimizationPreset.detect(service));

            OptimizationPreset.BALANCED.apply(service);
            assertEquals(OptimizationPreset.BALANCED, OptimizationPreset.detect(service));
            assertTrue(service.enabled(OptimizationCatalog.MATRIX_SCRATCH.key()));
            assertFalse(service.enabled(OptimizationCatalog.WARP_POSITION_PROJECTION.key()));
            assertTrue(service.enabled(OptimizationCatalog.UPLOAD_ELISION.key()));
            assertTrue(service.enabled(OptimizationCatalog.EXTENDED_INTERPOLATION_SIBLING_ELISION.key()));
            assertTrue(service.enabled(OptimizationCatalog.WARP_DEFORM_EDIT_ACCELERATION.key()));
            assertFalse(service.enabled(OptimizationCatalog.INPUT_PATH_ELISION.key()));
            assertFalse(service.enabled(OptimizationCatalog.UNIFORM_LOCATION_CACHE.key()));
            assertTrue(service.enabled(OptimizationCatalog.INCREMENTAL_UPDATE.key()));
            assertTrue(service.enabled(OptimizationCatalog.INCREMENTAL_UPDATE_AFFECTERS.key()));
            assertFalse(service.enabled(OptimizationCatalog.ASYNC_READBACK.key()));
            assertTrue(service.enabled(OptimizationCatalog.MESA_GL_THREAD.key()));

            OptimizationPreset.HEAVY_EDITING.apply(service);
            assertEquals(OptimizationPreset.HEAVY_EDITING, OptimizationPreset.detect(service));
            assertTrue(service.enabled(OptimizationCatalog.UPLOAD_ELISION.key()));
            assertTrue(service.enabled(OptimizationCatalog.MODEL_OPEN_ACCELERATION.key()));
            assertTrue(service.enabled(OptimizationCatalog.RUNTIME_EXPORT_ACCELERATION.key()));
            assertTrue(service.enabled(OptimizationCatalog.INCREMENTAL_UPDATE.key()));
            assertTrue(service.enabled(OptimizationCatalog.ASYNC_READBACK.key()));
            assertFalse(service.enabled(OptimizationCatalog.UNIFORM_LOCATION_CACHE.key()));
            assertFalse(service.enabled(OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION.key()));
            assertFalse(service.enabled(OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE.key()));
            assertFalse(service.enabled(OptimizationCatalog.IMAGE_ARCHIVE_REUSE.key()));

            OptimizationPreset.OFF.apply(service);
            assertEquals(OptimizationPreset.OFF, OptimizationPreset.detect(service));
        }
    }

    @Test
    void presetAndRecommendationKeysExistInAllSixLocalizationBundles() throws IOException {
        final List<String> requiredKeys = List.of(
                "settings.performance.preset",
                "settings.performance.preset.tooltip",
                "settings.performance.preset.off",
                "settings.performance.preset.balanced",
                "settings.performance.preset.heavy-editing",
                "settings.performance.preset.custom",
                "settings.performance.recommendation.tooltip");
        for (final String bundleName : BUNDLES) {
            final Properties bundle = loadBundle(bundleName);
            for (final String key : requiredKeys) {
                final String value = bundle.getProperty(key);
                assertNotNull(value, bundleName + " missing key " + key);
                assertFalse(value.isBlank(), bundleName + " blank key " + key);
            }
        }
    }

    private static Properties loadBundle(final String name) throws IOException {
        try (InputStream stream =
                OptimizationPresetTest.class.getClassLoader().getResourceAsStream("META-INF/turboism/i18n/" + name)) {
            assertNotNull(stream, name + " missing");
            final Properties properties = new Properties();
            properties.load(stream);
            return properties;
        }
    }
}
