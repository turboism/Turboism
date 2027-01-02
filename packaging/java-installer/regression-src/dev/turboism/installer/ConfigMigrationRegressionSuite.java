package dev.turboism.installer;

import static dev.turboism.installer.ConfigMergeRegressionSupport.CURRENT_OPTIMIZATION_DEFAULTS_VERSION;
import static dev.turboism.installer.ConfigMergeRegressionSupport.check;
import static dev.turboism.installer.ConfigMergeRegressionSupport.deleteTree;
import static dev.turboism.installer.ConfigMergeRegressionSupport.listener;
import static dev.turboism.installer.ConfigMergeRegressionSupport.validRuntimeConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression checks for canonical identity, schema migration, defaults upgrades, and validation. */
final class ConfigMigrationRegressionSuite {

    private ConfigMigrationRegressionSuite() {}

    /** R8.4: the runtime-config ownership gate — only a foreign format string fails closed. */
    static void canonicalIdentity() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-canon-");
        Path cfg = dir.resolve("config.json");
        try {
            Files.write(
                    cfg,
                    ("{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                                    + "\"worktreeId\":\"canonical-test\",\"logLevel\":\"DEBUG\"}")
                            .getBytes(StandardCharsets.UTF_8));
            Map<String, Object> loaded = ConfigMerge.loadExisting(dir);
            check(
                    "valid v1 loads and preserves unrelated fields",
                    loaded != null && "DEBUG".equals(loaded.get("logLevel")));
            String[] ownable = {
                "{\"schemaVersion\":1}",
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":\"1\"}",
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":2}",
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1.5}",
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1.0}",
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":18446744073709551617}",
                "{\"unknownField\":true,\"schemaVersion\":9,\"logLevel\":\"DEBUG\"}",
            };
            for (String text : ownable) {
                Files.write(cfg, text.getBytes(StandardCharsets.UTF_8));
                try {
                    Map<String, Object> document = ConfigMerge.loadExisting(dir);
                    check("ownable document loads: " + text, document != null);
                    Map<String, Object> normalized = ConfigMerge.normalizeToCurrent(document);
                    ConfigMerge.validateCurrent(normalized);
                    check(
                            "normalization emits valid v1: " + text,
                            Long.valueOf(1L).equals(normalized.get("schemaVersion"))
                                    && "turboism.runtime.config".equals(normalized.get("format")));
                } catch (ConfigMerge.ConfigException unexpected) {
                    check("ownable document loads: " + text, false);
                }
                check("normalization never mutated the source", text.equals(Files.readString(cfg)));
            }
            Files.write(
                    cfg, "{\"format\":\"other.runtime.config\",\"schemaVersion\":1}".getBytes(StandardCharsets.UTF_8));
            try {
                ConfigMerge.loadExisting(dir);
                check("foreign format is rejected", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("foreign format is rejected", true);
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** Ownable documents normalize to v1; valid values carry, everything else is dropped. */
    static void runtimeConfigMigration() throws Exception {
        Path dir = Files.createTempDirectory("cfg-migrate-");
        Path cfg = dir.resolve("config.json");
        try {
            String legacyText = "{\"worktreeId\":\"legacy-runtime\","
                    + "\"pluginDirs\":[\"custom-plugins\"],\"logLevel\":\"DEBUG\","
                    + "\"disabledPlugins\":[\"dev.turboism.plugin.fixture\"],"
                    + "\"useTextIcon\":true,\"cubismJvm\":\"bundled\"}";
            Files.writeString(cfg, legacyText, StandardCharsets.UTF_8);
            Map<String, Object> legacy = ConfigMerge.loadExisting(dir);
            check(
                    "schema-less legacy config is admitted as v0",
                    legacy != null && ConfigMerge.schemaVersion(legacy) == 0L);
            Map<String, Object> migrated = ConfigMerge.normalizeToCurrent(legacy);
            check(
                    "v0 normalization publishes current identity",
                    Long.valueOf(1L).equals(migrated.get("schemaVersion"))
                            && "turboism.runtime.config".equals(migrated.get("format")));
            check(
                    "v0 normalization preserves user settings",
                    "DEBUG".equals(migrated.get("logLevel"))
                            && List.of("custom-plugins").equals(migrated.get("pluginDirs"))
                            && List.of("dev.turboism.plugin.fixture").equals(migrated.get("disabledPlugins"))
                            && Boolean.TRUE.equals(migrated.get("useTextIcon")));
            @SuppressWarnings("unchecked")
            Map<String, Object> launcher = (Map<String, Object>) migrated.get("launcher");
            check(
                    "v0 normalization lifts legacy JVM choice into launcher",
                    "bundled".equals(launcher.get("cubismJvm")));

            Map<String, Object> invalidKnownValue = new LinkedHashMap<>();
            invalidKnownValue.put("logLevel", "BOGUS");
            Map<String, Object> salvaged = ConfigMerge.normalizeToCurrent(invalidKnownValue);
            ConfigMerge.validateCurrent(salvaged);
            check("invalid known value is dropped during normalization", !salvaged.containsKey("logLevel"));

            Map<String, Object> unknown = new LinkedHashMap<>();
            unknown.put("legacyUnknown", true);
            Map<String, Object> stripped = ConfigMerge.normalizeToCurrent(unknown);
            ConfigMerge.validateCurrent(stripped);
            check("unknown fields are dropped during normalization", !stripped.containsKey("legacyUnknown"));

            Map<String, Object> future = new LinkedHashMap<>();
            future.put("format", "turboism.runtime.config");
            future.put("schemaVersion", 7L);
            future.put("worktreeId", "future-runtime");
            future.put("logLevel", "DEBUG");
            future.put("futureField", Map.of("nested", true));
            future.put("launcher", Map.of("futureLauncherFlag", Boolean.TRUE, "memoryProfile", "balanced4g"));
            Map<String, Object> downgraded = ConfigMerge.normalizeToCurrent(future);
            ConfigMerge.validateCurrent(downgraded);
            check(
                    "future schema normalizes to v1 keeping valid values",
                    Long.valueOf(1L).equals(downgraded.get("schemaVersion"))
                            && "future-runtime".equals(downgraded.get("worktreeId"))
                            && "DEBUG".equals(downgraded.get("logLevel"))
                            && !downgraded.containsKey("futureField")
                            && "balanced4g".equals(((Map<?, ?>) downgraded.get("launcher")).get("memoryProfile"))
                            && !((Map<?, ?>) downgraded.get("launcher")).containsKey("futureLauncherFlag"));

            Map<String, Object> conflicted = new LinkedHashMap<>();
            conflicted.put("cubismJvm", "bundled");
            conflicted.put("launcher", Map.of("cubismJvm", "graalvm"));
            Map<String, Object> resolved = ConfigMerge.normalizeToCurrent(conflicted);
            check(
                    "legacy root JVM field loses to launcher",
                    "graalvm".equals(((Map<?, ?>) resolved.get("launcher")).get("cubismJvm"))
                            && !resolved.containsKey("cubismJvm"));
        } finally {
            deleteTree(dir);
        }
    }

    /** Validates v0.70.2 defaults migration across listener, OFF preset, and idempotency. */
    static void legacyOptimizationDefaultsMigration() throws Exception {
        final List<String> promotedKeys = List.of(
                "incrementalUpdate",
                "incrementalUpdateAffecters",
                "mesaGlThread",
                "meshInterpolation",
                "shaderUniform",
                "matrixScratch",
                "modelInstanceCoalesce",
                "extendedInterpolationSiblingElision",
                "warpGridInterpolation",
                "warpNormalPointElision",
                "cameraMatrixCache",
                "renderPassTraversal",
                "meshHitTest",
                "sceneHandlerCache",
                "cursorValidationElision",
                "parameterRowRepaint");

        // 1. Real v0.70.2 saved config: modelUpdateSkip=true, atlasLoading=true, 13 promoted=false,
        // plus an explicit uploadElision=false and default-off uniformLocationCache/warpPositionProjection=false.
        final Path upgradeHome = Files.createTempDirectory("listener-v0702-upgrade-");
        try {
            final Map<String, Object> legacyLauncher = new LinkedHashMap<>();
            legacyLauncher.put("cubismJvm", "graalvm");
            legacyLauncher.put("modelUpdateSkip", Boolean.TRUE);
            legacyLauncher.put("uploadElision", Boolean.FALSE);
            legacyLauncher.put("uniformLocationCache", Boolean.FALSE);
            legacyLauncher.put("warpPositionProjection", Boolean.FALSE);
            for (String key : promotedKeys) {
                legacyLauncher.put(key, Boolean.FALSE);
            }
            final Map<String, Object> legacyConfig = validRuntimeConfig();
            legacyConfig.put("atlasLoading", Boolean.TRUE);
            legacyConfig.put("launcher", legacyLauncher);
            ConfigMerge.write(upgradeHome, legacyConfig);

            listener(upgradeHome, "full").beforePacks(List.of());
            check(
                    "v0.70.2 valid v1 defaults migration creates no corrupt backup",
                    !Files.exists(upgradeHome.resolve("config.json.corrupt.bak")));
            final Map<String, Object> migrated = ConfigMerge.loadExisting(upgradeHome);
            ConfigMerge.validateCurrent(migrated);
            check(
                    "v0.70.2 defaults migration stamps optimizationDefaultsVersion=2",
                    Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                            .equals(migrated.get("optimizationDefaultsVersion")));
            final Map<?, ?> migratedLauncher = (Map<?, ?>) migrated.get("launcher");
            for (String key : promotedKeys) {
                check("v0.70.2 promoted key flipped to true: " + key, Boolean.TRUE.equals(migratedLauncher.get(key)));
            }
            check(
                    "v0.70.2 explicit false on pre-existing default-ON switch survives",
                    Boolean.FALSE.equals(migratedLauncher.get("uploadElision")));
            check(
                    "v0.70.2 default-OFF switch stays false",
                    Boolean.FALSE.equals(migratedLauncher.get("uniformLocationCache"))
                            && Boolean.FALSE.equals(migratedLauncher.get("warpPositionProjection")));

            // Post-migration explicit false opt-out stays false across subsequent installer runs.
            final Map<String, Object> editedLauncher = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : migratedLauncher.entrySet()) {
                editedLauncher.put((String) entry.getKey(), entry.getValue());
            }
            editedLauncher.put("warpGridInterpolation", Boolean.FALSE);
            editedLauncher.put("mesaGlThread", Boolean.FALSE);
            migrated.put("launcher", editedLauncher);
            ConfigMerge.write(upgradeHome, migrated);
            final String beforeSecondInstall =
                    Files.readString(upgradeHome.resolve("config.json"), StandardCharsets.UTF_8);
            listener(upgradeHome, "full").beforePacks(List.of());
            check(
                    "post-migration opt-out is idempotent across re-installs",
                    beforeSecondInstall.equals(
                            Files.readString(upgradeHome.resolve("config.json"), StandardCharsets.UTF_8)));
        } finally {
            deleteTree(upgradeHome);
        }

        // 2. Explicit OFF preset respects false choices and records optimizationDefaultsVersion=2.
        final Path offHome = Files.createTempDirectory("listener-v0702-off-");
        try {
            final Map<String, Object> offLauncher = new LinkedHashMap<>();
            offLauncher.put("cubismJvm", "graalvm");
            offLauncher.put("modelUpdateSkip", Boolean.FALSE);
            for (String key : promotedKeys) {
                offLauncher.put(key, Boolean.FALSE);
            }
            final Map<String, Object> offConfig = validRuntimeConfig();
            offConfig.put("atlasLoading", Boolean.FALSE);
            offConfig.put("launcher", offLauncher);
            ConfigMerge.write(offHome, offConfig);

            listener(offHome, "full").beforePacks(List.of());
            final Map<String, Object> migratedOff = ConfigMerge.loadExisting(offHome);
            ConfigMerge.validateCurrent(migratedOff);
            check(
                    "OFF preset migration records optimizationDefaultsVersion=2",
                    Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                            .equals(migratedOff.get("optimizationDefaultsVersion")));
            final Map<?, ?> migratedOffLauncher = (Map<?, ?>) migratedOff.get("launcher");
            for (String key : promotedKeys) {
                check("OFF preset preserves false for " + key, Boolean.FALSE.equals(migratedOffLauncher.get(key)));
            }
            check(
                    "OFF preset sets absent default-ON switches to false",
                    Boolean.FALSE.equals(migratedOffLauncher.get("warpDeformEditAcceleration"))
                            && Boolean.FALSE.equals(migratedOff.get("atlasInteractiveRender")));
        } finally {
            deleteTree(offHome);
        }

        // 3. v0.70.3-beta.3 (optimizationDefaultsVersion=1) promotes ONLY mesaGlThread while preserving
        // all other explicit opt-outs.
        final Path v1UpgradeHome = Files.createTempDirectory("listener-v1-upgrade-");
        try {
            final Map<String, Object> v1Launcher = new LinkedHashMap<>();
            v1Launcher.put("cubismJvm", "graalvm");
            v1Launcher.put("modelUpdateSkip", Boolean.TRUE);
            v1Launcher.put("mesaGlThread", Boolean.FALSE);
            v1Launcher.put("shaderUniform", Boolean.FALSE);
            v1Launcher.put("matrixScratch", Boolean.FALSE);
            v1Launcher.put("uploadElision", Boolean.FALSE);
            v1Launcher.put("uniformLocationCache", Boolean.FALSE);
            final Map<String, Object> v1Config = validRuntimeConfig();
            v1Config.put("optimizationDefaultsVersion", 1L);
            v1Config.put("atlasLoading", Boolean.TRUE);
            v1Config.put("launcher", v1Launcher);
            ConfigMerge.write(v1UpgradeHome, v1Config);

            listener(v1UpgradeHome, "full").beforePacks(List.of());
            check(
                    "v1 valid defaults migration creates no corrupt backup",
                    !Files.exists(v1UpgradeHome.resolve("config.json.corrupt.bak")));
            final Map<String, Object> migratedV1 = ConfigMerge.loadExisting(v1UpgradeHome);
            ConfigMerge.validateCurrent(migratedV1);
            check(
                    "v1 defaults migration stamps optimizationDefaultsVersion=2",
                    Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                            .equals(migratedV1.get("optimizationDefaultsVersion")));
            final Map<?, ?> migratedV1Launcher = (Map<?, ?>) migratedV1.get("launcher");
            check(
                    "v1 migration flips mesaGlThread to true",
                    Boolean.TRUE.equals(migratedV1Launcher.get("mesaGlThread")));
            check(
                    "v1 migration preserves all other explicit opt-outs",
                    Boolean.FALSE.equals(migratedV1Launcher.get("shaderUniform"))
                            && Boolean.FALSE.equals(migratedV1Launcher.get("matrixScratch"))
                            && Boolean.FALSE.equals(migratedV1Launcher.get("uploadElision"))
                            && Boolean.FALSE.equals(migratedV1Launcher.get("uniformLocationCache")));
        } finally {
            deleteTree(v1UpgradeHome);
        }

        // 4. v1 explicit OFF preset stays OFF without turning on mesaGlThread.
        final Path v1OffHome = Files.createTempDirectory("listener-v1-off-");
        try {
            final Map<String, Object> v1OffLauncher = new LinkedHashMap<>();
            v1OffLauncher.put("cubismJvm", "graalvm");
            v1OffLauncher.put("modelUpdateSkip", Boolean.FALSE);
            v1OffLauncher.put("mesaGlThread", Boolean.FALSE);
            v1OffLauncher.put("shaderUniform", Boolean.FALSE);
            final Map<String, Object> v1OffConfig = validRuntimeConfig();
            v1OffConfig.put("optimizationDefaultsVersion", 1L);
            v1OffConfig.put("atlasLoading", Boolean.FALSE);
            v1OffConfig.put("launcher", v1OffLauncher);
            ConfigMerge.write(v1OffHome, v1OffConfig);

            listener(v1OffHome, "full").beforePacks(List.of());
            final Map<String, Object> migratedV1Off = ConfigMerge.loadExisting(v1OffHome);
            ConfigMerge.validateCurrent(migratedV1Off);
            check(
                    "v1 OFF preset migration records optimizationDefaultsVersion=2",
                    Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                            .equals(migratedV1Off.get("optimizationDefaultsVersion")));
            final Map<?, ?> migratedV1OffLauncher = (Map<?, ?>) migratedV1Off.get("launcher");
            check(
                    "v1 OFF preset preserves mesaGlThread=false and other false flags",
                    Boolean.FALSE.equals(migratedV1OffLauncher.get("mesaGlThread"))
                            && Boolean.FALSE.equals(migratedV1OffLauncher.get("shaderUniform"))
                            && Boolean.FALSE.equals(migratedV1OffLauncher.get("warpDeformEditAcceleration"))
                            && Boolean.FALSE.equals(migratedV1Off.get("atlasInteractiveRender")));
        } finally {
            deleteTree(v1OffHome);
        }

        // 5. v2 config promotes only incrementalUpdate + incrementalUpdateAffecters and preserves other opt-outs.
        final Path v2UpgradeHome = Files.createTempDirectory("listener-v2-upgrade-");
        try {
            final Map<String, Object> v2Launcher = new LinkedHashMap<>();
            v2Launcher.put("cubismJvm", "graalvm");
            v2Launcher.put("modelUpdateSkip", Boolean.TRUE);
            v2Launcher.put("incrementalUpdate", Boolean.FALSE);
            v2Launcher.put("incrementalUpdateAffecters", Boolean.FALSE);
            v2Launcher.put("mesaGlThread", Boolean.FALSE);
            v2Launcher.put("uploadElision", Boolean.FALSE);
            final Map<String, Object> v2Config = validRuntimeConfig();
            v2Config.put("optimizationDefaultsVersion", 2L);
            v2Config.put("atlasLoading", Boolean.TRUE);
            v2Config.put("launcher", v2Launcher);
            ConfigMerge.write(v2UpgradeHome, v2Config);

            listener(v2UpgradeHome, "full").beforePacks(List.of());
            final Map<String, Object> migratedV2 = ConfigMerge.loadExisting(v2UpgradeHome);
            ConfigMerge.validateCurrent(migratedV2);
            check(
                    "v2 defaults migration stamps optimizationDefaultsVersion=3",
                    Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                            .equals(migratedV2.get("optimizationDefaultsVersion")));
            final Map<?, ?> migratedV2Launcher = (Map<?, ?>) migratedV2.get("launcher");
            check(
                    "v2 migration flips incrementalUpdate and incrementalUpdateAffecters to true",
                    Boolean.TRUE.equals(migratedV2Launcher.get("incrementalUpdate"))
                            && Boolean.TRUE.equals(migratedV2Launcher.get("incrementalUpdateAffecters")));
            check(
                    "v2 migration preserves explicit mesaGlThread and uploadElision opt-outs",
                    Boolean.FALSE.equals(migratedV2Launcher.get("mesaGlThread"))
                            && Boolean.FALSE.equals(migratedV2Launcher.get("uploadElision")));
        } finally {
            deleteTree(v2UpgradeHome);
        }

        // 6. Fresh template stamps optimizationDefaultsVersion=3.
        check(
                "fresh config template records optimizationDefaultsVersion=3",
                Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                        .equals(ConfigMerge.loadTemplate().get("optimizationDefaultsVersion")));
    }

    /** Installer-side validation must accept exactly the runtime-config v1 value contract. */
    static void runtimeConfigValidation() throws Exception {
        ConfigMerge.validateCurrent(validRuntimeConfig());
        check("valid runtime config passes installer validation", true);
        for (Boolean value : List.of(Boolean.FALSE, Boolean.TRUE)) {
            Map<String, Object> source = validRuntimeConfig();
            source.put("meshTriangulationEdgeIndex", value);
            source.put("atlasLoading", value);
            source.put("atlasInteractiveRender", value);
            source.put("triangulationSpatialIndex", value);
            source.put("modelOpenAcceleration", value);
            source.put("runtimeExportAcceleration", value);
            source.put("meshEditAcceleration", value);
            source.put("memoryLeakMitigation", value);
            source.put("psdPassThroughBlend", value);
            ConfigMerge.validateCurrent(source);
            Map<String, Object> merged =
                    ConfigMerge.applyPolicy(source, ConfigMerge.mergeDisabled(source, Set.of(), Set.of(), false));
            ConfigMerge.validateCurrent(merged);
            check(
                    "meshTriangulationEdgeIndex " + value + " survives installer upgrade",
                    value.equals(merged.get("meshTriangulationEdgeIndex")));
            check("atlasLoading " + value + " survives installer upgrade", value.equals(merged.get("atlasLoading")));
            check(
                    "atlasInteractiveRender " + value + " survives installer upgrade",
                    value.equals(merged.get("atlasInteractiveRender")));
            check(
                    "triangulationSpatialIndex " + value + " survives installer upgrade",
                    value.equals(merged.get("triangulationSpatialIndex")));
            check(
                    "modelOpenAcceleration " + value + " survives installer upgrade",
                    value.equals(merged.get("modelOpenAcceleration")));
            check(
                    "runtimeExportAcceleration " + value + " survives installer upgrade",
                    value.equals(merged.get("runtimeExportAcceleration")));
            check(
                    "meshEditAcceleration " + value + " survives installer upgrade",
                    value.equals(merged.get("meshEditAcceleration")));
            check(
                    "memoryLeakMitigation " + value + " survives installer upgrade",
                    value.equals(merged.get("memoryLeakMitigation")));
            check(
                    "psdPassThroughBlend " + value + " survives installer upgrade",
                    value.equals(merged.get("psdPassThroughBlend")));
        }

        List<Map<String, Object>> invalid = new java.util.ArrayList<>();
        Map<String, Object> invalidEdgeIndex = validRuntimeConfig();
        invalidEdgeIndex.put("meshTriangulationEdgeIndex", "false");
        invalid.add(invalidEdgeIndex);
        Map<String, Object> unknown = validRuntimeConfig();
        unknown.put("unknownField", true);
        invalid.add(unknown);
        Map<String, Object> badWorktree = validRuntimeConfig();
        badWorktree.put("worktreeId", "Bad");
        invalid.add(badWorktree);
        Map<String, Object> scalarPluginDirs = validRuntimeConfig();
        scalarPluginDirs.put("pluginDirs", "plugins");
        invalid.add(scalarPluginDirs);
        Map<String, Object> nonTextPluginDir = validRuntimeConfig();
        nonTextPluginDir.put("pluginDirs", List.of(42L));
        invalid.add(nonTextPluginDir);
        Map<String, Object> badLogLevel = validRuntimeConfig();
        badLogLevel.put("logLevel", "BOGUS");
        invalid.add(badLogLevel);
        Map<String, Object> badLogLimitType = validRuntimeConfig();
        badLogLimitType.put("maxLogStorageMiB", "128");
        invalid.add(badLogLimitType);
        Map<String, Object> badLogLimitRange = validRuntimeConfig();
        badLogLimitRange.put("maxLogStorageMiB", 0L);
        invalid.add(badLogLimitRange);
        Map<String, Object> badLocale = validRuntimeConfig();
        badLocale.put("locale", "xx");
        invalid.add(badLocale);
        Map<String, Object> badSafeMode = validRuntimeConfig();
        badSafeMode.put("safeMode", "false");
        invalid.add(badSafeMode);
        Map<String, Object> badUseTextIcon = validRuntimeConfig();
        badUseTextIcon.put("useTextIcon", "true");
        invalid.add(badUseTextIcon);
        Map<String, Object> badHooks = validRuntimeConfig();
        badHooks.put("hooks", Map.of("startup", Map.of("skipSplash", "false")));
        invalid.add(badHooks);
        Map<String, Object> badLauncher = validRuntimeConfig();
        badLauncher.put("launcher", Map.of("cubismJvm", "other"));
        invalid.add(badLauncher);
        Map<String, Object> badReduceAutoBackup = validRuntimeConfig();
        badReduceAutoBackup.put("reduceAutoBackup", "true");
        invalid.add(badReduceAutoBackup);
        Map<String, Object> badAtlasBbox = validRuntimeConfig();
        badAtlasBbox.put("atlasTileBbox", "true");
        invalid.add(badAtlasBbox);
        Map<String, Object> badSpatialIndex = validRuntimeConfig();
        badSpatialIndex.put("triangulationSpatialIndex", "true");
        invalid.add(badSpatialIndex);
        Map<String, Object> badModelOpen = validRuntimeConfig();
        badModelOpen.put("modelOpenAcceleration", "true");
        invalid.add(badModelOpen);
        Map<String, Object> badRuntimeExport = validRuntimeConfig();
        badRuntimeExport.put("runtimeExportAcceleration", "true");
        invalid.add(badRuntimeExport);
        Map<String, Object> badMeshEdit = validRuntimeConfig();
        badMeshEdit.put("meshEditAcceleration", "true");
        invalid.add(badMeshEdit);
        Map<String, Object> badMemoryLeak = validRuntimeConfig();
        badMemoryLeak.put("memoryLeakMitigation", "true");
        invalid.add(badMemoryLeak);
        Map<String, Object> badPsdPassThrough = validRuntimeConfig();
        badPsdPassThrough.put("psdPassThroughBlend", "true");
        invalid.add(badPsdPassThrough);
        Map<String, Object> badTextureAtlas = validRuntimeConfig();
        badTextureAtlas.put("textureAtlas", Map.of("algorithmId", 7L));
        invalid.add(badTextureAtlas);
        Map<String, Object> badTextureAtlasField = validRuntimeConfig();
        badTextureAtlasField.put("textureAtlas", Map.of("mystery", true));
        invalid.add(badTextureAtlasField);
        Map<String, Object> badGuide = validRuntimeConfig();
        badGuide.put("guide", Map.of("showOnStartup", "false"));
        invalid.add(badGuide);
        Map<String, Object> badGuideField = validRuntimeConfig();
        badGuideField.put("guide", Map.of("mystery", true));
        invalid.add(badGuideField);

        Map<String, Object> withGuide = validRuntimeConfig();
        withGuide.put("guide", Map.of("showOnStartup", Boolean.FALSE));
        ConfigMerge.validateCurrent(withGuide);
        check("guide.showOnStartup boolean passes installer validation", true);
        check(
                "normalization keeps a recorded guide dismissal",
                Boolean.FALSE.equals(
                        ((Map<?, ?>) ConfigMerge.normalizeToCurrent(withGuide).get("guide")).get("showOnStartup")));
        Map<String, Object> legacyGuide = new java.util.LinkedHashMap<>();
        legacyGuide.put("worktreeId", "legacy-guide");
        legacyGuide.put("guide", Map.of("showOnStartup", Boolean.FALSE));
        legacyGuide.put("futureField", Boolean.TRUE);
        check(
                "normalization carries the guide state from a legacy document",
                Boolean.FALSE.equals(
                        ((Map<?, ?>) ConfigMerge.normalizeToCurrent(legacyGuide).get("guide")).get("showOnStartup")));

        Map<String, Object> withTextureAtlas = validRuntimeConfig();
        withTextureAtlas.put("textureAtlas", Map.of("algorithmId", "maxrects", "parallel", Boolean.TRUE));
        ConfigMerge.validateCurrent(withTextureAtlas);
        check("textureAtlas fields pass installer validation", true);
        Map<String, Object> badLauncherZgc = validRuntimeConfig();
        badLauncherZgc.put("launcher", Map.of("cubismJvm", "bundled", "zgc", "yes"));
        invalid.add(badLauncherZgc);

        Map<String, Object> withZgc = validRuntimeConfig();
        withZgc.put("launcher", Map.of("cubismJvm", "bundled", "zgc", Boolean.TRUE));
        ConfigMerge.validateCurrent(withZgc);
        check("launcher.zgc boolean passes installer validation", true);

        Map<String, Object> badLauncherGc = validRuntimeConfig();
        badLauncherGc.put("launcher", Map.of("cubismJvm", "bundled", "gc", "serial"));
        invalid.add(badLauncherGc);
        for (final String gc : List.of("g1", "zgc", "shenandoah")) {
            Map<String, Object> withGc = validRuntimeConfig();
            withGc.put("launcher", Map.of("cubismJvm", "bundled", "gc", gc));
            ConfigMerge.validateCurrent(withGc);
            check("launcher.gc " + gc + " passes installer validation", true);
        }

        Map<String, Object> withMeshInterpolation = validRuntimeConfig();
        withMeshInterpolation.put("launcher", Map.of("cubismJvm", "bundled", "meshInterpolation", Boolean.TRUE));
        ConfigMerge.validateCurrent(withMeshInterpolation);
        check("launcher.meshInterpolation boolean passes installer validation", true);

        Map<String, Object> badLauncherMeshInterpolation = validRuntimeConfig();
        badLauncherMeshInterpolation.put("launcher", Map.of("cubismJvm", "bundled", "meshInterpolation", "yes"));
        invalid.add(badLauncherMeshInterpolation);

        Map<String, Object> badLauncherProfile = validRuntimeConfig();
        badLauncherProfile.put("launcher", Map.of("cubismJvm", "bundled", "memoryProfile", "extreme16g"));
        invalid.add(badLauncherProfile);
        Map<String, Object> badLauncherProfileType = validRuntimeConfig();
        badLauncherProfileType.put("launcher", Map.of("cubismJvm", "bundled", "memoryProfile", 42L));
        invalid.add(badLauncherProfileType);

        // Installer-only serialization/merge coverage for all profile tokens.
        // RuntimeInstallerConfigRoundTripTest supplies real runtime-saved input.
        for (final String tier : List.of("system", "balanced4g", "balanced4gFastSoft")) {
            Map<String, Object> persisted = validRuntimeConfig();
            persisted.put("launcher", Map.of("cubismJvm", "bundled", "memoryProfile", tier));
            Path profileHome = Files.createTempDirectory("cfg-profile-");
            ConfigMerge.write(profileHome, persisted);
            Map<String, Object> loaded = ConfigMerge.loadExisting(profileHome);
            ConfigMerge.validateCurrent(loaded);
            Map<String, Object> relaunched =
                    ConfigMerge.applyPolicy(loaded, ConfigMerge.mergeDisabled(loaded, Set.of(), Set.of(), false));
            Object preserved = ((Map<?, ?>) relaunched.get("launcher")).get("memoryProfile");
            check("launcher.memoryProfile " + tier + " survives installer upgrade", tier.equals(preserved));
        }

        Map<String, Object> persistedOpt = validRuntimeConfig();
        persistedOpt.put("launcher", Map.of("cubismJvm", "bundled", "meshInterpolation", Boolean.TRUE));
        Path optHome = Files.createTempDirectory("cfg-opt-");
        ConfigMerge.write(optHome, persistedOpt);
        Map<String, Object> loadedOpt = ConfigMerge.loadExisting(optHome);
        ConfigMerge.validateCurrent(loadedOpt);
        Map<String, Object> relaunchedOpt =
                ConfigMerge.applyPolicy(loadedOpt, ConfigMerge.mergeDisabled(loadedOpt, Set.of(), Set.of(), false));
        Object preservedOpt = ((Map<?, ?>) relaunchedOpt.get("launcher")).get("meshInterpolation");
        check("launcher.meshInterpolation survives installer upgrade", Boolean.TRUE.equals(preservedOpt));

        Map<String, Object> persistedWarpOpt = validRuntimeConfig();
        persistedWarpOpt.put("launcher", Map.of("cubismJvm", "bundled", "warpDeformEditAcceleration", Boolean.FALSE));
        Path warpOptHome = Files.createTempDirectory("cfg-warp-opt-");
        ConfigMerge.write(warpOptHome, persistedWarpOpt);
        Map<String, Object> loadedWarpOpt = ConfigMerge.loadExisting(warpOptHome);
        ConfigMerge.validateCurrent(loadedWarpOpt);
        Map<String, Object> relaunchedWarpOpt = ConfigMerge.applyPolicy(
                loadedWarpOpt, ConfigMerge.mergeDisabled(loadedWarpOpt, Set.of(), Set.of(), false));
        Object preservedWarpOpt = ((Map<?, ?>) relaunchedWarpOpt.get("launcher")).get("warpDeformEditAcceleration");
        check("launcher.warpDeformEditAcceleration survives installer upgrade", Boolean.FALSE.equals(preservedWarpOpt));

        for (int index = 0; index < invalid.size(); index++) {
            try {
                ConfigMerge.validateCurrent(invalid.get(index));
                check("invalid runtime config fixture " + index + " is rejected", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("invalid runtime config fixture " + index + " is rejected", true);
            }
        }
    }
}
