package dev.turboism.installer;

import com.izforge.izpack.api.adaptator.IXMLElement;
import com.izforge.izpack.api.adaptator.impl.XMLElementImpl;
import com.izforge.izpack.api.data.InstallData;
import com.izforge.izpack.api.exception.InstallerException;
import com.izforge.izpack.api.resource.Messages;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Deterministic, stdlib-only regression harness for the bounded config merge
 * (R8 findings). Runs before the live-install matrix; exercises the exact
 * classes shipped in the installer:
 *
 *  - strict RFC 8259 number lexing (leading zeros, missing fraction/exponent
 *    digits, malformed spellings) while preserving valid large
 *    integer/decimal/exponent values via Long/BigDecimal without non-finite
 *    output;
 *  - the runtime-config ownership gate: only a foreign {@code format} string
 *    fails closed without source mutation, while any other parseable document
 *    is normalized to the current v1 schema;
 *  - normalization preserves every user-owned field with a valid value and
 *    drops unknown fields, invalid values, and stale schema identities;
 *  - the consumed-bytes size cap: exactly MAX bytes load, MAX+1 bytes fail
 *    closed, and concurrent growth is detected deterministically from bytes
 *    actually consumed (the same branch a grown file always trips once it
 *    exceeds the bound), never from a size snapshot and with no production
 *    fault switch;
 *  - atomic replacement with ATOMIC_MOVE + REPLACE_EXISTING.
 *
 * Invocation: java -cp <jar> dev.turboism.installer.ConfigMergeRegression
 */
public final class ConfigMergeRegression {

    private static final String HEX64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final long CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 2L;

    public static void main(String[] args) throws Exception {
        strictNumbers();
        unicodeEscapeUsesAsciiHexOnly();
        platformPolicy();
        canonicalIdentity();
        runtimeConfigMigration();
        legacyOptimizationDefaultsMigration();
        runtimeConfigValidation();
        pluginSelectionUpdatesCurrentConfig();
        listenerAppliesSelectionAndPreservesNoOpBytes();
        invalidConfigBlocksManagedRetirement();
        preNormalizeBackupRetainsTheDroppedDocument();
        malformedUtf8();
        sizeBoundary();
        concurrentGrowth();
        atomicReplacement();
        eulaAcknowledgements();
        managedStateCleanup();
        managedStateBackupConfinement();
        windowsProgramsKnownFolder();
        bomHandling();
        retiredPluginCleanup();
        System.out.println("ConfigMergeRegression: all checks passed");
    }

    private static void check(String name, boolean cond) {
        if (!cond) {
            System.err.println("FAIL: " + name);
            System.exit(1);
        }
        System.out.println("  ok: " + name);
    }

    private static Map<String, Object> seedConfig() {
        Map<String, Object> seed = new LinkedHashMap<>();
        seed.put("format", "turboism.runtime.config");
        seed.put("schemaVersion", 1L);
        seed.put("worktreeId", "installer-seed");
        seed.put("pluginDirs", List.of("plugins"));
        seed.put("logLevel", "DEBUG");
        return seed;
    }

    /** R8.3: strict number lexing. */
    private static void strictNumbers() {
        String[] bad = {"01", "-01", "1.", "1e", "1e+", "1e-", ".5", "+1", "1.2.3", "--1", "1a", "0x1", "1e1.5", "-", ""
        };
        for (String n : bad) {
            try {
                BoundedJson.parse("{\"x\":" + n + "}");
                check("strict number rejects '" + n + "'", false);
            } catch (BoundedJson.JsonException expected) {
                check("strict number rejects '" + n + "'", true);
            }
        }
        String[] good = {
            "0",
            "-0",
            "123",
            "-123",
            "0.5",
            "-0.25",
            "1e10",
            "1E+10",
            "1e-5",
            "1.5e300",
            "123456789012345678901234567890",
            "1e400",
            "10.25e-3"
        };
        for (String n : good) {
            try {
                Object v = BoundedJson.parse("{\"x\":" + n + "}");
                check("strict number accepts '" + n + "'", true);
            } catch (BoundedJson.JsonException e) {
                check("strict number accepts '" + n + "' (got " + e.getMessage() + ")", false);
            }
        }
        // large exponent must round-trip as valid finite JSON
        String s = BoundedJson.serialize(BoundedJson.parse("{\"x\":1e400}"));
        check(
                "1e400 serializes as finite JSON (" + s + ")",
                s.contains("1E+400") && !s.contains("Infinity") && !s.contains("NaN"));
        // large integers stay exact
        String big = BoundedJson.serialize(BoundedJson.parse("{\"x\":123456789012345678901234567890}"));
        check("large integer round-trips exactly (" + big + ")", big.contains("123456789012345678901234567890"));
    }

    /** JSON Unicode escapes accept only RFC 8259 ASCII hexadecimal digits. */
    private static void unicodeEscapeUsesAsciiHexOnly() throws Exception {
        for (String[] fixture : List.of(new String[] {"Arabic-Indic", "١"}, new String[] {"fullwidth", "０"})) {
            final String label = fixture[0];
            final String invalid = "{\"value\":\"\\u" + fixture[1] + "000\"}";
            try {
                BoundedJson.parse(invalid);
                check(label + " Unicode escape rejects non-ASCII hex", false);
            } catch (BoundedJson.JsonException expected) {
                check(label + " Unicode escape rejects non-ASCII hex", true);
            }

            final Path home = Files.createTempDirectory("cfg-merge-unicode-");
            final Path config = home.resolve("config.json");
            final byte[] source = ("{\"format\":\"turboism.runtime.config\"," + "\"schemaVersion\":1,\"note\":\"\\u"
                            + fixture[1] + "000\"}")
                    .getBytes(StandardCharsets.UTF_8);
            try {
                Files.write(config, source);
                try {
                    ConfigMerge.loadExisting(home);
                    check(label + " Unicode escape fails closed through config merge", false);
                } catch (ConfigMerge.ConfigException expected) {
                    check(label + " Unicode escape fails closed through config merge", true);
                }
                check(
                        label + " Unicode escape leaves config bytes unchanged",
                        java.util.Arrays.equals(source, Files.readAllBytes(config)));
            } finally {
                deleteTree(home);
            }
        }
    }

    /** Full on any supported host is admitted and preserves current-schema config. */
    private static void platformPolicy() throws Exception {
        final String originalOs = System.getProperty("os.name");
        final String originalArchitecture = System.getProperty("os.arch");
        System.setProperty("os.name", "Windows 11");
        try {
            System.setProperty("os.arch", "amd64");
            final Path fullHome = Files.createTempDirectory("installer-policy-full-");
            final Path fullConfig = fullHome.resolve("config.json");
            try {
                Files.writeString(fullConfig, validConfig("full"), StandardCharsets.UTF_8);
                listener(fullHome, "full").beforePacks(List.of());
                check("Windows x64 Full admits install", true);
                check(
                        "Windows x64 Full preserves current-schema config bytes",
                        validConfig("full").equals(Files.readString(fullConfig, StandardCharsets.UTF_8)));
            } finally {
                deleteTree(fullHome);
            }

            for (String mode : List.of("thin", "lite")) {
                final Path home = Files.createTempDirectory("installer-policy-" + mode + "-");
                final Path config = home.resolve("config.json");
                try {
                    Files.writeString(config, validConfig(mode), StandardCharsets.UTF_8);
                    listener(home, mode).beforePacks(List.of());
                    check("Windows " + mode + " proceeds without platform restrictions", true);
                    check(
                            "Windows " + mode + " preserves current-schema config bytes",
                            validConfig(mode).equals(Files.readString(config, StandardCharsets.UTF_8)));
                } finally {
                    deleteTree(home);
                }
            }
        } finally {
            restoreSystemProperty("os.name", originalOs);
            restoreSystemProperty("os.arch", originalArchitecture);
        }
    }

    private static TurboismInstallerListener listener(Path home, String mode) {
        final Map<String, String> variables = new LinkedHashMap<>();
        variables.put(TurboismInstallerListener.INSTALL_PATH_VAR, home.toString());
        variables.put(TurboismInstallerListener.INSTALL_GROUP_VAR, mode);
        variables.put(TurboismInstallerListener.BUNDLED_PLUGINS_VAR, "dev.turboism.plugin.fixture");
        final Messages messages = (Messages) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {Messages.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "get" -> String.valueOf(arguments[0]);
                    case "getMessages" -> Map.of();
                    case "newMessages" -> proxy;
                    case "add" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final InstallData data = (InstallData) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {InstallData.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getVariable" -> variables.get(arguments[0]);
                    case "setVariable" -> {
                        variables.put((String) arguments[0], (String) arguments[1]);
                        yield null;
                    }
                    case "getSelectedPacks" -> List.of();
                    case "getMessages" -> messages;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return new TurboismInstallerListener(data);
    }

    private static String validConfig(String marker) {
        return "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                + "\"worktreeId\":\"policy-" + marker + "\","
                + "\"pluginDirs\":[\"plugins\"],"
                + "\"disabledPlugins\":[\"dev.turboism.plugin.fixture\"]}";
    }

    private static void restoreSystemProperty(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    /** R8.4: the runtime-config ownership gate — only a foreign format string fails closed. */
    private static void canonicalIdentity() throws Exception {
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
    private static void runtimeConfigMigration() throws Exception {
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
    private static void legacyOptimizationDefaultsMigration() throws Exception {
        final List<String> promotedKeys = List.of(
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

        // 5. Fresh template stamps optimizationDefaultsVersion=2.
        check(
                "fresh config template records optimizationDefaultsVersion=2",
                Long.valueOf(CURRENT_OPTIMIZATION_DEFAULTS_VERSION)
                        .equals(ConfigMerge.loadTemplate().get("optimizationDefaultsVersion")));
    }

    private static Map<String, Object> validRuntimeConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("format", "turboism.runtime.config");
        config.put("schemaVersion", 1L);
        config.put("worktreeId", "installer-test");
        config.put("pluginDirs", List.of("plugins"));
        config.put("logLevel", "INFO");
        config.put("maxLogStorageMiB", 100L);
        config.put("safeMode", Boolean.FALSE);
        config.put("useTextIcon", Boolean.TRUE);
        config.put(
                "hooks",
                Map.of(
                        "disabledIds", List.of(),
                        "denylistedClasses", List.of(),
                        "startup", Map.of("skipSplash", Boolean.FALSE)));
        config.put("launcher", Map.of("cubismJvm", "graalvm"));
        return config;
    }

    /** Installer-side validation must accept exactly the runtime-config v1 value contract. */
    private static void runtimeConfigValidation() throws Exception {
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

    /** Installer selection updates only disabledPlugins and retains every other valid user field. */
    private static void pluginSelectionUpdatesCurrentConfig() throws Exception {
        Map<String, Object> current = validRuntimeConfig();
        current.put("worktreeId", "user-runtime");
        current.put("pluginDirs", List.of("custom-plugins"));
        current.put("logLevel", "DEBUG");
        current.put("disabledPlugins", List.of("dev.turboism.plugin.alpha", "dev.turboism.plugin.unrelated"));

        List<String> disabled = ConfigMerge.mergeDisabled(
                current,
                Set.of("dev.turboism.plugin.alpha", "dev.turboism.plugin.beta"),
                Set.of("dev.turboism.plugin.alpha"),
                false);
        Map<String, Object> updated = ConfigMerge.applyPolicy(current, disabled);

        check(
                "selection enables a reselected bundled plugin",
                !((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.alpha"));
        check(
                "selection disables an unchecked bundled plugin",
                ((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.beta"));
        check(
                "selection preserves unrelated disabled plugins",
                ((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.unrelated"));
        check(
                "selection preserves user-owned worktree and plugin paths",
                "user-runtime".equals(updated.get("worktreeId"))
                        && List.of("custom-plugins").equals(updated.get("pluginDirs")));
        check(
                "selection preserves unrelated settings",
                "DEBUG".equals(updated.get("logLevel")) && Boolean.TRUE.equals(updated.get("useTextIcon")));
        current.put("reduceAutoBackup", Boolean.TRUE);
        Map<String, Object> preserved = ConfigMerge.applyPolicy(current, disabled);
        check("selection preserves reduceAutoBackup", Boolean.TRUE.equals(preserved.get("reduceAutoBackup")));
        ConfigMerge.validateCurrent(preserved);
        ConfigMerge.validateCurrent(updated);

        Map<String, Object> sameSetDifferentOrder = new LinkedHashMap<>(updated);
        sameSetDifferentOrder.put(
                "disabledPlugins", List.of("dev.turboism.plugin.unrelated", "dev.turboism.plugin.beta"));
        check(
                "selection no-op comparison ignores disabled plugin order",
                ConfigMerge.disabledSelectionMatches(sameSetDifferentOrder, disabled));

        // A default full install selects every bundled plugin, so a persisted acp entry must be
        // removed while an unrelated disabled id survives. The fresh template disables nothing.
        final Map<String, Object> acpDisabled = validRuntimeConfig();
        acpDisabled.put("disabledPlugins", List.of("dev.turboism.plugin.acp", "dev.turboism.plugin.unrelated"));
        final Set<String> defaultBundled = Set.of("dev.turboism.plugin.acp", "dev.turboism.plugin.mcp");
        final List<String> defaultFull = ConfigMerge.mergeDisabled(acpDisabled, defaultBundled, defaultBundled, false);
        check(
                "a default full selection enables the bundled acp plugin",
                !defaultFull.contains("dev.turboism.plugin.acp"));
        check(
                "a default full selection preserves an unrelated disabled plugin",
                defaultFull.contains("dev.turboism.plugin.unrelated"));
        check(
                "the fresh config template disables no plugin",
                !ConfigMerge.loadTemplate().containsKey("disabledPlugins"));

        Path oversizedHome = Files.createTempDirectory("cfg-write-limit-").resolve("new-home");
        Map<String, Object> oversized = validRuntimeConfig();
        oversized.put("diagnostics", Map.of("blob", "x".repeat(65_536)));
        try {
            ConfigMerge.write(oversizedHome, oversized);
            check("oversized updated config is rejected before home creation", false);
        } catch (ConfigMerge.ConfigException expected) {
            check("oversized updated config is rejected before home creation", !Files.exists(oversizedHome));
        } finally {
            deleteTree(oversizedHome.getParent());
        }
    }

    /** The actual listener applies selection and preserves bytes for a semantic no-op. */
    private static void listenerAppliesSelectionAndPreservesNoOpBytes() throws Exception {
        final Path home = Files.createTempDirectory("listener-selection-");
        final Path config = home.resolve("config.json");
        try {
            final String original = "{\n"
                    + "  \"format\": \"turboism.runtime.config\",\n"
                    + "  \"schemaVersion\": 1,\n"
                    + "  \"worktreeId\": \"listener-selection\",\n"
                    + "  \"pluginDirs\": [\"custom-plugins\"],\n"
                    + "  \"logLevel\": \"DEBUG\"\n"
                    + "}\n";
            Files.writeString(config, original, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            Map<String, Object> updated = ConfigMerge.loadExisting(home);
            check(
                    "listener Lite disables the bundled plugin",
                    updated != null && List.of("dev.turboism.plugin.fixture").equals(updated.get("disabledPlugins")));
            check(
                    "listener selection preserves unrelated current fields",
                    "listener-selection".equals(updated.get("worktreeId"))
                            && List.of("custom-plugins").equals(updated.get("pluginDirs"))
                            && "DEBUG".equals(updated.get("logLevel")));

            final String semanticNoOp = "{\n"
                    + "  \"format\": \"turboism.runtime.config\",\n"
                    + "  \"schemaVersion\": 1,\n"
                    + "  \"worktreeId\": \"listener-selection\",\n"
                    + "  \"disabledPlugins\": [\n"
                    + "    \"dev.turboism.plugin.unrelated\",\n"
                    + "    \"dev.turboism.plugin.fixture\"\n"
                    + "  ]\n"
                    + "}\n";
            Files.writeString(config, semanticNoOp, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "listener preserves exact bytes for a semantic selection no-op",
                    semanticNoOp.equals(Files.readString(config, StandardCharsets.UTF_8)));
        } finally {
            deleteTree(home);
        }
    }

    /**
     * A foreign-format config still aborts before managed JAR retirement, while
     * an ownable config carrying invalid values is normalized and lets the
     * install proceed.
     */
    private static void invalidConfigBlocksManagedRetirement() throws Exception {
        final Path home = Files.createTempDirectory("listener-invalid-config-");
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        final Path retired = plugins.resolve("retired.jar");
        final Path config = home.resolve("config.json");
        final String foreign =
                "{\"format\":\"other.runtime.config\"," + "\"schemaVersion\":1,\"worktreeId\":\"listener-invalid\"}";
        try {
            writePluginJar(retired, "dev.turboism.plugin.logfilter");
            Files.writeString(config, foreign, StandardCharsets.UTF_8);
            try {
                listener(home, "lite").beforePacks(List.of());
                check("foreign config aborts listener", false);
            } catch (RuntimeException expected) {
                check("foreign config aborts listener", true);
            }
            check("foreign config leaves retired managed JAR untouched", Files.exists(retired));
            check(
                    "foreign config bytes remain unchanged",
                    foreign.equals(Files.readString(config, StandardCharsets.UTF_8)));

            final String ownable = "{\"format\":\"turboism.runtime.config\","
                    + "\"schemaVersion\":1,\"worktreeId\":\"listener-invalid\","
                    + "\"logLevel\":\"BOGUS\",\"unknownField\":true}";
            Files.writeString(config, ownable, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            Map<String, Object> normalized = ConfigMerge.loadExisting(home);
            ConfigMerge.validateCurrent(normalized);
            check(
                    "ownable invalid config normalizes instead of aborting",
                    normalized != null
                            && "listener-invalid".equals(normalized.get("worktreeId"))
                            && !normalized.containsKey("logLevel")
                            && !normalized.containsKey("unknownField"));
            check("normalized install retires the managed JAR", !Files.exists(retired));
        } finally {
            deleteTree(home);
        }
    }

    /**
     * N1: normalizing an ownable config keeps exactly one image of the bytes it replaces, while a
     * current v1 document (only {@code disabledPlugins} updated) and a fresh install keep none.
     */
    private static void preNormalizeBackupRetainsTheDroppedDocument() throws Exception {
        final Path home = Files.createTempDirectory("listener-pre-normalize-");
        final Path config = home.resolve("config.json");
        final Path backup = home.resolve(ConfigMerge.CORRUPT_BACKUP_FILE);
        try {
            final String legacy = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"logLevel\":\"BOGUS\",\"legacyUnknown\":true}";
            Files.writeString(config, legacy, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "normalization keeps the pre-normalize config image",
                    Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS)
                            && legacy.equals(Files.readString(backup, StandardCharsets.UTF_8)));
            check(
                    "normalization still publishes the v1 document",
                    !Files.readString(config, StandardCharsets.UTF_8).contains("legacyUnknown"));

            final String second = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"safeMode\":\"false\"}";
            Files.writeString(config, second, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "a second normalization replaces the single image",
                    second.equals(Files.readString(backup, StandardCharsets.UTF_8)));
            try (var siblings = Files.list(home)) {
                check(
                        "pre-normalize retention is exactly one file",
                        siblings.filter(path -> path.getFileName().toString().contains("corrupt.bak"))
                                        .count()
                                == 1);
            }

            final String current = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"logLevel\":\"DEBUG\"}";
            Files.writeString(config, current, StandardCharsets.UTF_8);
            Files.deleteIfExists(backup);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "a current v1 selection update keeps no pre-normalize image",
                    !Files.exists(backup, LinkOption.NOFOLLOW_LINKS));
            Map<String, Object> applied = ConfigMerge.loadExisting(home);
            check(
                    "a current v1 selection update still applies the selection",
                    applied != null && List.of("dev.turboism.plugin.fixture").equals(applied.get("disabledPlugins")));

            // A symlinked image target is skipped, never followed or replaced.
            final Path outside = Files.createTempFile("cfg-pre-normalize-outside-", ".json");
            try {
                Files.deleteIfExists(backup);
                Files.createSymbolicLink(backup, outside);
                Files.writeString(config, legacy, StandardCharsets.UTF_8);
                listener(home, "lite").beforePacks(List.of());
                check(
                        "a symlinked pre-normalize image is skipped without following it",
                        Files.isSymbolicLink(backup) && Files.size(outside) == 0L);
            } catch (UnsupportedOperationException | java.nio.file.FileSystemException unsupported) {
                System.out.println("  skip: symbolic links are not creatable on this platform");
            } finally {
                Files.deleteIfExists(backup);
                Files.deleteIfExists(outside);
            }
        } finally {
            deleteTree(home);
        }
    }

    /** R8.1: consumed-bytes bound, exactly MAX loads, MAX+1 fails closed. */
    /**
     * R14: malformed UTF-8 in an unrelated string fails closed through the
     * typed ConfigException and the source bytes stay identical — the strict
     * decoder never replaces the malformed byte and rewrites the field.
     */
    private static void malformedUtf8() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-utf8-");
        Path cfg = dir.resolve("config.json");
        try {
            byte[] malformed = new byte[] {
                '{',
                '"',
                'f',
                'o',
                'r',
                'm',
                'a',
                't',
                '"',
                ':',
                '"',
                't',
                'u',
                'r',
                'b',
                'o',
                'i',
                's',
                'm',
                '.',
                'r',
                'u',
                'n',
                't',
                'i',
                'm',
                'e',
                '.',
                'c',
                'o',
                'n',
                'f',
                'i',
                'g',
                '"',
                ',',
                '"',
                's',
                'c',
                'h',
                'e',
                'm',
                'a',
                'V',
                'e',
                'r',
                's',
                'i',
                'o',
                'n',
                '"',
                ':',
                '1',
                ',',
                '"',
                'n',
                'o',
                't',
                'e',
                '"',
                ':',
                '"',
                'a',
                (byte) 0xFF,
                'b',
                '"',
                '}'
            };
            Files.write(cfg, malformed);
            try {
                ConfigMerge.loadExisting(dir);
                check("malformed UTF-8 fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("malformed UTF-8 fails closed", true);
            }
            check(
                    "malformed UTF-8 source bytes unchanged",
                    java.util.Arrays.equals(Files.readAllBytes(cfg), malformed));
            // contrast: the same document with valid UTF-8 loads and preserves
            // the unrelated field
            byte[] valid = ("{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                            + "\"worktreeId\":\"utf8-test\",\"diagnostics\":{\"note\":\"ab\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            Files.write(cfg, valid);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check(
                    "valid UTF-8 loads and preserves field",
                    m != null
                            && m.get("diagnostics") instanceof Map<?, ?>
                            && "ab".equals(((Map<?, ?>) m.get("diagnostics")).get("note")));
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * Installer manual-review r1: a single leading UTF-8 BOM (PowerShell 5.1
     * Set-Content -Encoding UTF8) is tolerated on every parse/read path and is
     * never serialized back; a second BOM, BOM-only documents and malformed
     * UTF-8 still fail closed. Rewriting a BOM-prefixed config produces a
     * BOM-less file.
     */
    private static void bomHandling() throws Exception {
        String doc = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                + "\"worktreeId\":\"bom-test\",\"logLevel\":\"DEBUG\"}";
        Object v = BoundedJson.parse("\uFEFF" + doc);
        check("BOM-prefixed document parses", v instanceof Map);
        String s = BoundedJson.serialize(v);
        check("serialization has no BOM", !s.startsWith("\uFEFF") && s.contains("\"logLevel\":\"DEBUG\""));
        check("non-BOM behavior unchanged", "{\"a\":1}".equals(BoundedJson.serialize(BoundedJson.parse("{\"a\":1}"))));
        try {
            BoundedJson.parse("\uFEFF\uFEFF{}");
            check("double BOM fails closed", false);
        } catch (BoundedJson.JsonException expected) {
            check("double BOM fails closed", true);
        }
        try {
            BoundedJson.parse("\uFEFF");
            check("BOM-only document fails closed", false);
        } catch (BoundedJson.JsonException expected) {
            check("BOM-only document fails closed", true);
        }
        String decoded = ConfigMerge.decodeUtf8Strict(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        check("decodeUtf8Strict accepts BOM bytes", decoded.startsWith("\uFEFF"));

        Path dir = Files.createTempDirectory("cfg-merge-bom-");
        Path cfg = dir.resolve("config.json");
        try {
            byte[] body = doc.getBytes(StandardCharsets.UTF_8);
            byte[] withBom = new byte[3 + body.length];
            withBom[0] = (byte) 0xEF;
            withBom[1] = (byte) 0xBB;
            withBom[2] = (byte) 0xBF;
            System.arraycopy(body, 0, withBom, 3, body.length);
            Files.write(cfg, withBom);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check("config merge with BOM input loads", m != null && "DEBUG".equals(m.get("logLevel")));
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(m, List.of()));
            byte[] rewritten = Files.readAllBytes(cfg);
            check(
                    "rewritten config has no BOM",
                    rewritten.length >= 3
                            && !(rewritten[0] == (byte) 0xEF
                                    && rewritten[1] == (byte) 0xBB
                                    && rewritten[2] == (byte) 0xBF)
                            && new String(rewritten, StandardCharsets.UTF_8).startsWith("{"));
            check("rewritten config reloads", ConfigMerge.loadExisting(dir) != null);
        } finally {
            deleteTree(dir);
        }
    }

    /** R8.1: consumed-bytes bound, exactly MAX loads, MAX+1 fails closed. */
    private static void sizeBoundary() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-size-");
        Path cfg = dir.resolve("config.json");
        try {
            // valid JSON of exactly MAX bytes: three strings at the parser's
            // string bound plus trailing whitespace (legal JSON)
            StringBuilder sb = new StringBuilder();
            sb.append("{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,")
                    .append("\"worktreeId\":\"boundary-test\",\"diagnostics\":{");
            int padLen = (int) BoundedJson.MAX_STRING_LEN;
            for (int i = 0; i < 3; i++) {
                if (i > 0) sb.append(',');
                sb.append("\"p")
                        .append(i)
                        .append("\":\"")
                        .append("x".repeat(padLen))
                        .append("\"");
            }
            sb.append("}}");
            int spaces = (int) ConfigMerge.MAX_CONFIG_BYTES - sb.length();
            check("boundary construction fits with padding", spaces >= 0);
            byte[] maxBytes = (sb + " ".repeat(spaces)).getBytes(StandardCharsets.UTF_8);
            check("boundary file is exactly MAX bytes", maxBytes.length == ConfigMerge.MAX_CONFIG_BYTES);
            Files.write(cfg, maxBytes);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check(
                    "exactly MAX bytes still loads",
                    m != null
                            && m.get("diagnostics") instanceof Map<?, ?>
                            && ((Map<?, ?>) m.get("diagnostics")).containsKey("p2"));
            // one more byte: the consumed-byte cap must fail closed, source intact
            Files.write(cfg, (new String(maxBytes, StandardCharsets.UTF_8) + " ").getBytes(StandardCharsets.UTF_8));
            try {
                ConfigMerge.loadExisting(dir);
                check("MAX+1 bytes fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("MAX+1 bytes fails closed", true);
            }
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * R8.1: deterministic concurrent growth. A writer appends bytes in a
     * tight loop (no sleeps) while the reader repeatedly runs readBounded.
     * The invariant asserted for every attempt: either a valid read of at
     * most MAX bytes or a fail-closed ConfigException — never more than MAX
     * consumed bytes and no other failure mode. Once the writer has pushed
     * the file past the bound, every subsequent attempt MUST fail closed, so
     * the oversized branch is observed deterministically; the growth-during-
     * read interleavings that the race produces exercise the exact same
     * consumed-byte check. No production fault switch is involved.
     */
    private static void concurrentGrowth() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-growth-");
        Path file = dir.resolve("config.json");
        try {
            Files.write(
                    file,
                    "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1}".getBytes(StandardCharsets.UTF_8));
            AtomicBoolean writerDone = new AtomicBoolean(false);
            Thread writer = new Thread(
                    () -> {
                        try (FileChannel ch =
                                FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                            ByteBuffer one = ByteBuffer.wrap(new byte[] {' '});
                            long total = ConfigMerge.MAX_CONFIG_BYTES + (128L * 1024);
                            for (long i = 0; i < total; i++) {
                                one.rewind();
                                ch.write(one);
                            }
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                        writerDone.set(true);
                    },
                    "config-growth-writer");
            writer.start();
            boolean sawOversized = false;
            long maxConsumed = 0;
            long attempts = 0;
            while (!sawOversized && attempts < 2_000_000) {
                attempts++;
                try {
                    byte[] bytes = ConfigMerge.readBounded(file);
                    maxConsumed = Math.max(maxConsumed, bytes.length);
                    if (bytes.length > ConfigMerge.MAX_CONFIG_BYTES) {
                        throw new AssertionError("readBounded returned more than MAX bytes");
                    }
                } catch (ConfigMerge.ConfigException expected) {
                    sawOversized = true;
                }
            }
            writer.join(60_000);
            check("concurrent growth: writer completed", writerDone.get());
            check("concurrent growth: oversized detection fired deterministically", sawOversized);
            check("concurrent growth: never consumed more than MAX bytes", maxConsumed <= ConfigMerge.MAX_CONFIG_BYTES);
            // after the writer finishes the file is far beyond MAX: the next
            // read MUST fail closed
            try {
                ConfigMerge.readBounded(file);
                check("concurrent growth: final grown read fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("concurrent growth: final grown read fails closed", true);
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** R8.2: atomic replacement with REPLACE_EXISTING over an existing config. */
    private static void atomicReplacement() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-replace-");
        try {
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(seedConfig(), List.of()));
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(seedConfig(), List.of("dev.turboism.plugin.x")));
            String text = Files.readString(dir.resolve("config.json"));
            check("second atomic write replaces the existing config", text.contains("dev.turboism.plugin.x"));
            check("replacement keeps canonical identity", text.contains("\"format\":\"turboism.runtime.config\""));
            Map<String, Object> reloaded = ConfigMerge.loadExisting(dir);
            check("replaced config reloads as canonical v1", reloaded != null);
        } finally {
            deleteTree(dir);
        }
    }

    /** Every GUI, console, and automated installation records four unambiguous acknowledgements. */
    private static void eulaAcknowledgements() throws Exception {
        final Map<String, String> variables = new LinkedHashMap<>();
        final InstallData data = installData(variables);
        final EulaAcknowledgementPanelAutomationHelper automation = new EulaAcknowledgementPanelAutomationHelper();
        final IXMLElement accepted = acknowledgementRecord(true);

        automation.runAutomated(data, accepted);
        check("complete automated EULA record is accepted", EulaAcknowledgements.allAccepted(data));

        final IXMLElement omitted = acknowledgementRecord(true);
        omitted.removeChild(omitted.getChildren().get(0));
        check(
                "missing automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), omitted));

        final IXMLElement denied = acknowledgementRecord(true);
        denied.getChildren().get(0).setAttribute("accepted", "false");
        check(
                "false automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), denied));

        final IXMLElement duplicate = acknowledgementRecord(true);
        IXMLElement repeated = new XMLElementImpl("acknowledgement", duplicate);
        repeated.setAttribute("id", EulaAcknowledgements.KEYS[0]);
        repeated.setAttribute("accepted", "true");
        duplicate.addChild(repeated);
        check(
                "duplicate automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), duplicate));

        final IXMLElement unknown = acknowledgementRecord(true);
        unknown.getChildren().get(0).setAttribute("id", "unknown");
        check(
                "unknown automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), unknown));

        final IXMLElement consoleRecord = new XMLElementImpl("panel");
        EulaAcknowledgements.writeRecord(true, consoleRecord);
        check(
                "console installation record contains four accepted acknowledgements",
                consoleRecord.getChildrenNamed("acknowledgement").size() == EulaAcknowledgements.KEYS.length
                        && consoleRecord.getChildrenNamed("acknowledgement").stream()
                                .allMatch(entry -> "true".equals(entry.getAttribute("accepted"))));
    }

    private static IXMLElement acknowledgementRecord(boolean accepted) {
        final IXMLElement root = new XMLElementImpl("panel");
        EulaAcknowledgements.writeRecord(accepted, root);
        return root;
    }

    private static boolean automatedEulaRejected(
            EulaAcknowledgementPanelAutomationHelper automation, InstallData data, IXMLElement root) {
        try {
            automation.runAutomated(data, root);
            return false;
        } catch (InstallerException expected) {
            return true;
        }
    }

    private static InstallData installData(Map<String, String> variables) {
        return (InstallData) Proxy.newProxyInstance(
                ConfigMergeRegression.class.getClassLoader(),
                new Class<?>[] {InstallData.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getVariable" -> variables.get(arguments[0]);
                    case "setVariable" -> {
                        variables.put((String) arguments[0], (String) arguments[1]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** R5.4: dual-mode cleanup, exact takeover restoration, and conflict preservation. */
    private static void managedStateCleanup() throws Exception {
        Path dir = Files.createTempDirectory("cubism-managed-state-");
        Path shortcutDir = dir.resolve("Start Menu/Programs/Turboism");
        Path outsideDir = dir.resolve("outside");
        Path home = dir.resolve("home");
        Path cubismRoot = dir.resolve("cubism-root");
        Files.createDirectories(shortcutDir);
        Files.createDirectories(outsideDir);
        Files.createDirectories(home);
        Files.createDirectories(cubismRoot);
        Path managed = shortcutDir.resolve("Turboism Cubism 5.2 [fixture-A1B2C3D4E5F6].lnk");
        Path modernManaged = shortcutDir.resolve("Turboism_Cubism_5.0.00_Live2D_Cubism_5.0.00-A1B2C3D4E5F6.lnk");
        Path unrelated = shortcutDir.resolve("Turboism Configurator.lnk");
        Path outside = outsideDir.resolve("Turboism Cubism 5.2 [outside-A1B2C3D4E5F6].lnk");
        Path takeover = shortcutDir.resolve("Cubism Official.lnk");
        Path backup = home.resolve("installer/shortcut-backups/" + HEX64 + ".lnk");
        Files.createDirectories(backup.getParent());
        byte[] originalBytes = "original-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] managedBytes = "turboism-managed-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        Files.writeString(managed, "managed", StandardCharsets.UTF_8);
        Files.writeString(modernManaged, "modern-managed", StandardCharsets.UTF_8);
        Files.writeString(unrelated, "unrelated", StandardCharsets.UTF_8);
        Files.writeString(outside, "outside", StandardCharsets.UTF_8);
        Files.writeString(cubismRoot.resolve("sentinel.txt"), "unchanged", StandardCharsets.UTF_8);
        try {
            String valid = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"independent\",\"installations\":[{\"root\":\"" + jsonPath(cubismRoot)
                    + "\",\"version\":\"5.0.00\",\"selected\":true}],"
                    + "\"managedShortcuts\":[\"" + jsonPath(managed) + "\",\"" + jsonPath(modernManaged) + "\"],"
                    + "\"managedShortcutHashes\":[{\"path\":\"" + jsonPath(managed) + "\",\"sha256\":\""
                    + sha256(managed) + "\"},"
                    + "{\"path\":\"" + jsonPath(modernManaged) + "\",\"sha256\":\"" + sha256(modernManaged) + "\"}]}";
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), valid, StandardCharsets.UTF_8);
            check("managed state cleanup removes owned shortcut", ConfigMerge.cleanupManagedState(home, shortcutDir));
            check("managed shortcut removed", !Files.exists(managed));
            check("modern managed shortcut removed", !Files.exists(modernManaged));
            check("unrelated shortcut preserved", Files.exists(unrelated));
            check("outside shortcut preserved", Files.exists(outside));
            check("valid managed state removed", !Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));
            check(
                    "cleanup never writes Cubism root",
                    Files.readString(cubismRoot.resolve("sentinel.txt")).equals("unchanged"));

            Files.createDirectories(backup.getParent());
            Files.write(takeover, originalBytes);
            Files.write(backup, originalBytes);
            Files.write(takeover, managedBytes);
            String takeoverState = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"takeover\",\"installations\":[],\"managedShortcuts\":[],\"shortcutTakeovers\":[{"
                    + "\"shortcutPath\":\"" + jsonPath(takeover) + "\",\"backupPath\":\"installer/shortcut-backups/"
                    + HEX64 + ".lnk\","
                    + "\"originalSha256\":\"" + sha256Bytes(originalBytes) + "\",\"managedSha256\":\""
                    + sha256Bytes(managedBytes) + "\","
                    + "\"root\":\"C:/Cubism 5.2\",\"variant\":\"normal\",\"status\":\"active\"}]}";
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), takeoverState, StandardCharsets.UTF_8);
            check("takeover cleanup restores exact original bytes", ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "takeover restored bytes match",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), originalBytes));
            check("takeover backup removed after restore", !Files.exists(backup));
            check("takeover backup directory removed when empty", !Files.exists(backup.getParent()));
            check(
                    "takeover installer directory removed when empty",
                    !Files.exists(backup.getParent().getParent()));
            check(
                    "takeover state removed after restore",
                    !Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));

            Files.createDirectories(backup.getParent());
            Files.write(takeover, originalBytes);
            Files.write(backup, originalBytes);
            Files.write(takeover, "user-edited".getBytes(StandardCharsets.UTF_8));
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), takeoverState, StandardCharsets.UTF_8);
            check("takeover user edit is a conflict", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "conflict preserves edited shortcut",
                    Files.readString(takeover).equals("user-edited"));
            check("conflict preserves backup", Files.exists(backup));
            check("conflict preserves state", Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * R12: backup confinement is exact-name and chain-validated at use time.
     * A relocated 64-hex backup path below home and a linked backup directory
     * both fail closed with every recovery artifact preserved.
     */
    private static void managedStateBackupConfinement() throws Exception {
        Path dir = Files.createTempDirectory("cubism-backup-confinement-");
        Path shortcutDir = dir.resolve("Start Menu/Programs/Turboism");
        Path home = dir.resolve("home");
        Files.createDirectories(shortcutDir);
        Files.createDirectories(home.resolve("installer/shortcut-backups"));
        Path takeover = shortcutDir.resolve("Cubism Official.lnk");
        Path backup = home.resolve("installer/shortcut-backups/" + HEX64 + ".lnk");
        byte[] original = "original-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] managed = "turboism-managed-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(takeover, managed);
        Files.write(backup, original);
        Path state = home.resolve(ConfigMerge.INSTALLATION_STATE_FILE);
        try {
            String takeoverState = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"takeover\",\"installations\":[],\"managedShortcuts\":[],\"shortcutTakeovers\":[{"
                    + "\"shortcutPath\":\"" + jsonPath(takeover) + "\",\"backupPath\":\"installer/shortcut-backups/"
                    + HEX64 + ".lnk\","
                    + "\"originalSha256\":\"" + sha256Bytes(original) + "\",\"managedSha256\":\"" + sha256Bytes(managed)
                    + "\","
                    + "\"root\":\"C:/Cubism 5.2\",\"variant\":\"normal\",\"status\":\"active\"}]}";
            Files.writeString(state, takeoverState, StandardCharsets.UTF_8);
            check(
                    "normal confined backup restores exact bytes",
                    ConfigMerge.cleanupManagedState(home, shortcutDir)
                            && java.util.Arrays.equals(Files.readAllBytes(takeover), original));

            // relocated: a 64-hex name in a wrong directory below home fails closed
            Files.write(takeover, managed);
            Path relocated = home.resolve("installer/other/" + HEX64 + ".lnk");
            Files.createDirectories(relocated.getParent());
            Files.write(relocated, original);
            Files.writeString(
                    state,
                    takeoverState.replace("installer/shortcut-backups/" + HEX64, "installer/other/" + HEX64),
                    StandardCharsets.UTF_8);
            check("relocated backup path fails closed", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "relocated failure preserves managed shortcut",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), managed));
            check("relocated failure preserves state", Files.exists(state));
            check("relocated failure preserves backup", Files.exists(relocated));

            // linked backup directory: cleanup must fail closed before any read/delete
            Path escape = dir.resolve("escape");
            Files.createDirectories(escape);
            Path backupsLink = home.resolve("installer/shortcut-backups");
            try {
                Files.delete(backupsLink);
                Files.createSymbolicLink(backupsLink, escape);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                System.out.println("  skip: symbolic-link backup fixture unavailable");
                return;
            }
            Files.writeString(state, takeoverState, StandardCharsets.UTF_8);
            check("linked backup directory fails closed", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "linked failure preserves managed shortcut",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), managed));
            check("linked failure preserves state", Files.exists(state));
            check("linked failure preserves link target", Files.isDirectory(escape));
            check("linked failure preserves the link itself", Files.isSymbolicLink(backupsLink));
        } finally {
            deleteTree(dir);
        }
    }

    /** Windows cleanup must consume the queried Programs known-folder value. */
    private static void windowsProgramsKnownFolder() throws Exception {
        Path dir = Files.createTempDirectory("known-programs-");
        try {
            Path redirected = dir.resolve("redirected Start Menu/Programs")
                    .toAbsolutePath()
                    .normalize();
            Path shortcut = WindowsProgramsPath.parse("  " + redirected + System.lineSeparator());
            check(
                    "redirected Programs known folder resolves exact Turboism directory",
                    shortcut != null && shortcut.equals(redirected.resolve("Turboism")));
            check("relative Programs path fails closed", WindowsProgramsPath.parse("relative/Programs") == null);
            check(
                    "multi-line Programs output fails closed",
                    WindowsProgramsPath.parse(redirected + System.lineSeparator() + "foreign") == null);
        } finally {
            deleteTree(dir);
        }
    }

    private static String sha256(Path path) throws Exception {
        return sha256Bytes(Files.readAllBytes(path));
    }

    /**
     * Renders a path as a JSON string body.
     *
     * <p>A Windows path contains backslashes, and embedding one raw turns every
     * {@code C:\Users} into an invalid {@code \U} escape: the strict decoder then rejects the
     * fixture and the cleanup assertions fail for a reason unrelated to the behaviour under test.
     * Escaping here keeps the fixtures valid on every host platform.</p>
     */
    private static String jsonPath(Path path) {
        return path.toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String sha256Bytes(byte[] bytes) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] value = digest.digest(bytes);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : value) hex.append(String.format(java.util.Locale.ROOT, "%02X", b));
        return hex.toString();
    }

    /**
     * Retirement slice: managed-upgrade cleanup deletes only JARs proven by
     * their embedded plugin.json id to own a retired or superseded id (canonical
     * and renamed filenames alike); every unverifiable or foreign entry is
     * preserved, and mergeDisabled prunes exactly the retired/superseded ids
     * from disabledPlugins. Preserved or leftover retired descriptors are
     * additionally denied by the runtime PluginJarContract boundary
     * (PLUGIN_RETIRED_ID); config alone does not keep stale retired JARs
     * inactive.
     *
     * <p>{@code dev.turboism.plugin.backup} is the superseded webdav-backup id: a
     * stale {@code backup.jar} below plugins/ must go, while the replacement
     * {@code webdav-backup.jar} carrying {@code dev.turboism.plugin.webdav} must
     * survive with its new menu identity intact.</p>
     */
    private static void retiredPluginCleanup() throws Exception {
        Path dir = Files.createTempDirectory("retired-plugins-");
        Path home = dir.resolve("home");
        Path plugins = home.resolve(ConfigMerge.PLUGIN_DIR);
        Path outside = dir.resolve("outside");
        Files.createDirectories(plugins);
        Files.createDirectories(outside);
        try {
            // matching embedded id -> deleted under canonical and renamed names
            Path canonical = plugins.resolve("log-filter.jar");
            writePluginJar(canonical, "dev.turboism.plugin.logfilter");
            Path renamed = plugins.resolve("renamed-archive.jar");
            writePluginJar(renamed, "dev.turboism.plugin.renderopt");
            // known filename with another plugin id -> preserved
            Path foreign = plugins.resolve("clip-mask.jar");
            writePluginJar(foreign, "dev.turboism.plugin.someone-else");
            // retained successor id must never be deleted
            Path successor = plugins.resolve("clipmask-viewer.jar");
            writePluginJar(successor, "dev.turboism.plugin.clipmask-viewer");
            // webdav-backup rename: the stale pre-rename JAR is removed under its
            // shipped name, and the current payload name with the new id survives
            Path superseded = plugins.resolve("backup.jar");
            writePluginJar(superseded, "dev.turboism.plugin.backup");
            Path renamedStale = plugins.resolve("webdav-backup-old.jar");
            writePluginJar(renamedStale, "dev.turboism.plugin.backup");
            Path replacement = plugins.resolve("webdav-backup.jar");
            writePluginJar(replacement, "dev.turboism.plugin.webdav");
            // unreadable entries -> preserved
            Files.writeString(plugins.resolve("perf-opt.jar"), "not a zip archive");
            Files.writeString(plugins.resolve("notes.txt"), "not a jar");
            Files.createDirectories(plugins.resolve("subdir"));
            // valid zip without the canonical descriptor -> preserved
            Path noDescriptor = plugins.resolve("render-opt.jar");
            try (java.util.zip.ZipOutputStream zip =
                    new java.util.zip.ZipOutputStream(Files.newOutputStream(noDescriptor))) {
                zip.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
                zip.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            // outside the managed plugins dir -> never inspected or changed
            Path outsideJar = outside.resolve("log-filter.jar");
            writePluginJar(outsideJar, "dev.turboism.plugin.logfilter");

            ConfigMerge.retireManagedPlugins(home);

            check("retired canonical jar removed", !Files.exists(canonical));
            check("retired renamed jar removed", !Files.exists(renamed));
            check("foreign-id jar preserved", Files.exists(foreign));
            check("retained successor jar preserved", Files.exists(successor));
            check("superseded backup.jar removed", !Files.exists(superseded));
            check("renamed superseded backup jar removed", !Files.exists(renamedStale));
            check("webdav-backup.jar replacement preserved", Files.exists(replacement));
            check("unreadable jar preserved", Files.exists(plugins.resolve("perf-opt.jar")));
            check("non-jar file preserved", Files.exists(plugins.resolve("notes.txt")));
            check("directory entry preserved", Files.isDirectory(plugins.resolve("subdir")));
            check("descriptor-less jar preserved", Files.exists(noDescriptor));
            check("outside-home jar untouched", Files.exists(outsideJar));

            // symlinked retired jar entry fails closed (link and target kept)
            try {
                Path linkTarget = dir.resolve("linked-target.jar");
                writePluginJar(linkTarget, "dev.turboism.plugin.logfilter");
                Path link = plugins.resolve("linked-retired.jar");
                Files.createSymbolicLink(link, linkTarget);
                ConfigMerge.retireManagedPlugins(home);
                check("symlinked retired jar preserved (link itself)", Files.isSymbolicLink(link));
                check("symlink target untouched", Files.exists(linkTarget));
                Files.delete(link);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                System.out.println("  skip: symbolic-link plugin fixture unavailable");
            }

            // disabledPlugins pruning: exactly the retired/superseded ids are pruned
            Map<String, Object> seed = seedConfig();
            seed.put(
                    "disabledPlugins",
                    List.of(
                            "dev.turboism.plugin.logfilter",
                            "dev.turboism.plugin.clipmask",
                            "dev.turboism.plugin.perfopt",
                            "dev.turboism.plugin.renderopt",
                            "dev.turboism.plugin.backup",
                            "dev.turboism.plugin.mesh-edit-mirror-axis-enhance",
                            "dev.turboism.plugin.other"));
            List<String> disabled = ConfigMerge.mergeDisabled(
                    seed,
                    java.util.Set.of("dev.turboism.plugin.mesh-edit-mirror-axis-enhance"),
                    java.util.Set.of("dev.turboism.plugin.mesh-edit-mirror-axis-enhance"),
                    false);
            check(
                    "retired ids pruned from disabledPlugins",
                    !disabled.contains("dev.turboism.plugin.logfilter")
                            && !disabled.contains("dev.turboism.plugin.clipmask")
                            && !disabled.contains("dev.turboism.plugin.perfopt")
                            && !disabled.contains("dev.turboism.plugin.renderopt")
                            && !disabled.contains("dev.turboism.plugin.backup")
                            && !disabled.contains("dev.turboism.plugin.mesh-edit-mirror-axis-enhance")
                            && disabled.contains("dev.turboism.plugin.other")
                            && disabled.equals(disabled.stream().sorted().toList()));

            // absent plugins directory and empty home are a no-op
            ConfigMerge.retireManagedPlugins(dir.resolve("empty"));
            check("absent plugins directory is a no-op", true);
        } finally {
            deleteTree(dir);
        }
    }

    private static void writePluginJar(Path jar, String id) throws Exception {
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry(ConfigMerge.PLUGIN_JSON_ENTRY));
            String meta = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3," + "\"id\":\"" + id
                    + "\",\"name\":\"Fixture " + id + "\"}";
            zip.write(meta.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static void deleteTree(Path dir) {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (IOException ignored) {
            // best effort
        }
    }
}
