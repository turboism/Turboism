package dev.turboism.installer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Runtime-config v1 schema validation, tolerant normalization, and optimization-defaults migration
 * used by {@link ConfigMerge}.
 */
final class ConfigSchemaNormalizer {

    private static final String RUNTIME_CONFIG_FORMAT = "turboism.runtime.config";
    private static final long CURRENT_SCHEMA_VERSION = 1L;
    private static final String OPTIMIZATION_DEFAULTS_VERSION_FIELD = "optimizationDefaultsVersion";
    private static final long UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION = 0L;
    private static final long V1_OPTIMIZATION_DEFAULTS_VERSION = 1L;
    private static final long CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 2L;
    private static final String MESA_GL_THREAD_FIELD = "mesaGlThread";
    private static final Set<String> V1_FIELDS = Set.of(
            "format",
            "schemaVersion",
            OPTIMIZATION_DEFAULTS_VERSION_FIELD,
            "worktreeId",
            "pluginDirs",
            "disabledPlugins",
            "logLevel",
            "maxLogStorageMiB",
            "locale",
            "safeMode",
            "useTextIcon",
            "diagnostics",
            "hooks",
            "guide",
            "launcher",
            "textureAtlas",
            "reduceAutoBackup",
            "meshTriangulationHashFix",
            "atlasTileBbox",
            "atlasCacheReuse",
            "meshTriangulationEdgeIndex",
            "atlasLoading",
            "atlasInteractiveRender",
            "triangulationSpatialIndex",
            "modelOpenAcceleration",
            "runtimeExportAcceleration",
            "meshEditAcceleration",
            "memoryLeakMitigation",
            "psdPassThroughBlend",
            "clipMaskPicker",
            "animationBaking");
    private static final Set<String> ROOT_OPTIMIZATION_FIELDS = Set.of(
            "meshTriangulationHashFix",
            "atlasTileBbox",
            "atlasCacheReuse",
            "meshTriangulationEdgeIndex",
            "atlasLoading",
            "atlasInteractiveRender",
            "triangulationSpatialIndex",
            "modelOpenAcceleration",
            "runtimeExportAcceleration",
            "meshEditAcceleration",
            "memoryLeakMitigation",
            "psdPassThroughBlend",
            "clipMaskPicker",
            "animationBaking");
    private static final Set<String> LEGACY_PROMOTED_DEFAULT_OFF_FIELDS = Set.of(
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
    private static final Set<String> LOG_LEVELS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL");
    private static final Set<String> LOCALES = Set.of("system", "en", "ja", "ko", "zh-Hans", "zh-Hant");
    private static final Set<String> HOOK_FIELDS = Set.of("disabledIds", "denylistedClasses", "startup");
    private static final Set<String> STARTUP_FIELDS =
            Set.of("skipUpdateCheck", "skipSplash", "skipInformation", "separateExportSaveDirectory");
    private static final Set<String> GUIDE_FIELDS = Set.of("showOnStartup");
    private static final Set<String> LAUNCHER_FIELDS = Set.of(
            "cubismJvm",
            "graalVmPath",
            "gc",
            "zgc",
            "memoryProfile",
            "modelUpdateSkip",
            "incrementalUpdate",
            "incrementalUpdateAffecters",
            "uniformLocationCache",
            "uploadElision",
            "meshSetupElision",
            "inputPathElision",
            "mesaGlThread",
            "asyncReadback",
            "meshInterpolation",
            "shaderUniform",
            "matrixScratch",
            "imageArchiveReuse",
            "floatArrayParseCache",
            "textureUploadPreparation",
            "warpPositionProjection",
            "reinitPairElision",
            "clipMaskDeduplication",
            "clipMaskScissorClear",
            "extendedInterpolationIncrementalSetup",
            "modelInstanceCoalesce",
            "inspectorPropertyBypass",
            "extendedInterpolationSiblingElision",
            "warpGridInterpolation",
            "warpNormalPointElision",
            "cameraMatrixCache",
            "renderPassTraversal",
            "meshHitTest",
            "sceneHandlerCache",
            "cursorValidationElision",
            "parameterRowRepaint",
            "warpDeformEditAcceleration");
    private static final Set<String> TEXTURE_ATLAS_FIELDS = Set.of("algorithmId", "parallel");
    private static final Set<String> LEGACY_ROOT_LAUNCHER_FIELDS = Set.of("cubismJvm", "graalVmPath");
    private static final Set<String> BOOLEAN_LAUNCHER_FIELDS = Set.of(
            "zgc",
            "modelUpdateSkip",
            "incrementalUpdate",
            "incrementalUpdateAffecters",
            "uniformLocationCache",
            "uploadElision",
            "meshSetupElision",
            "inputPathElision",
            "mesaGlThread",
            "asyncReadback",
            "meshInterpolation",
            "shaderUniform",
            "matrixScratch",
            "imageArchiveReuse",
            "floatArrayParseCache",
            "textureUploadPreparation",
            "warpPositionProjection",
            "reinitPairElision",
            "clipMaskDeduplication",
            "clipMaskScissorClear",
            "extendedInterpolationIncrementalSetup",
            "modelInstanceCoalesce",
            "inspectorPropertyBypass",
            "extendedInterpolationSiblingElision",
            "warpGridInterpolation",
            "warpNormalPointElision",
            "cameraMatrixCache",
            "renderPassTraversal",
            "meshHitTest",
            "sceneHandlerCache",
            "cursorValidationElision",
            "parameterRowRepaint",
            "warpDeformEditAcceleration");
    private static final Set<String> GC_MODES = Set.of("g1", "zgc", "shenandoah");
    private static final Set<String> MEMORY_PROFILES = Set.of("system", "balanced4g", "balanced4gFastSoft");
    private static final Set<String> CUBISM_JVMS = Set.of("graalvm", "bundled");
    private static final Pattern WORKTREE_ID_PATTERN = Pattern.compile("^[a-z][a-z0-9-]{2,63}$");

    private ConfigSchemaNormalizer() {}

    static void requireOwnedFormat(Map<String, Object> map) throws ConfigMerge.ConfigException {
        final Object format = map.get("format");
        if (format instanceof String && !RUNTIME_CONFIG_FORMAT.equals(format)) {
            throw new ConfigMerge.ConfigException(
                    "config.json declares an unsupported runtime config format: " + format);
        }
    }

    static long schemaVersion(Map<String, Object> map) throws ConfigMerge.ConfigException {
        final Object schema = map.get("schemaVersion");
        if (schema == null) return 0L;
        if (!(schema instanceof Long)) {
            throw new ConfigMerge.ConfigException(
                    "existing config.json schemaVersion must be an integer token: " + schema);
        }
        final long value = (Long) schema;
        if (value < 0L) {
            throw new ConfigMerge.ConfigException("existing config.json schemaVersion is out of range: " + schema);
        }
        return value;
    }

    static void validateCurrent(Map<String, Object> map) throws ConfigMerge.ConfigException {
        requireAllowedFields(map, V1_FIELDS, "root");
        if (!RUNTIME_CONFIG_FORMAT.equals(map.get("format"))) {
            throw new ConfigMerge.ConfigException(
                    "existing config.json format does not match schemaVersion 1: " + map.get("format"));
        }
        if (schemaVersion(map) != CURRENT_SCHEMA_VERSION) {
            throw new ConfigMerge.ConfigException("existing config.json schemaVersion must be 1");
        }
        if (map.containsKey(OPTIMIZATION_DEFAULTS_VERSION_FIELD)) {
            final Object defaultsVersion = map.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD);
            if (!(defaultsVersion instanceof Long) || (Long) defaultsVersion < 1L) {
                throw new ConfigMerge.ConfigException(
                        "existing config.json optimizationDefaultsVersion must be a positive integer");
            }
        }

        final Object worktree = map.get("worktreeId");
        if (!(worktree instanceof String)
                || !WORKTREE_ID_PATTERN.matcher((String) worktree).matches()) {
            throw new ConfigMerge.ConfigException("existing config.json worktreeId is invalid");
        }

        if (map.containsKey("pluginDirs")) {
            final List<String> directories = requireStringList(map.get("pluginDirs"), "pluginDirs");
            for (String path : directories) {
                if (path.startsWith("/") || path.startsWith("\\\\") || path.contains("..")) {
                    throw new ConfigMerge.ConfigException(
                            "existing config.json pluginDirs contains an unsafe path: " + path);
                }
            }
        }
        if (map.containsKey("disabledPlugins")) {
            requireStringList(map.get("disabledPlugins"), "disabledPlugins");
        }

        if (map.containsKey("logLevel") && map.get("logLevel") != null) {
            final Object level = map.get("logLevel");
            if (!(level instanceof String) || !LOG_LEVELS.contains(level)) {
                throw new ConfigMerge.ConfigException("existing config.json logLevel is invalid: " + level);
            }
        }
        if (map.containsKey("maxLogStorageMiB")) {
            final Object limit = map.get("maxLogStorageMiB");
            if (!(limit instanceof Long) || (Long) limit < 1L || (Long) limit > 4_096L) {
                throw new ConfigMerge.ConfigException(
                        "existing config.json maxLogStorageMiB must be an integer from 1 to 4096");
            }
        }
        if (map.containsKey("locale")) {
            final Object locale = map.get("locale");
            if (!(locale instanceof String) || !LOCALES.contains(locale)) {
                throw new ConfigMerge.ConfigException("existing config.json locale is invalid: " + locale);
            }
        }
        if (map.containsKey("safeMode") && !(map.get("safeMode") instanceof Boolean)) {
            throw new ConfigMerge.ConfigException("existing config.json safeMode must be a boolean");
        }
        if (map.containsKey("useTextIcon") && !(map.get("useTextIcon") instanceof Boolean)) {
            throw new ConfigMerge.ConfigException("existing config.json useTextIcon must be a boolean");
        }
        for (String field : List.of(
                "reduceAutoBackup",
                "meshTriangulationHashFix",
                "atlasTileBbox",
                "atlasCacheReuse",
                "meshTriangulationEdgeIndex",
                "atlasLoading",
                "atlasInteractiveRender",
                "triangulationSpatialIndex",
                "modelOpenAcceleration",
                "runtimeExportAcceleration",
                "meshEditAcceleration",
                "memoryLeakMitigation",
                "psdPassThroughBlend",
                "clipMaskPicker",
                "animationBaking")) {
            if (map.containsKey(field) && !(map.get(field) instanceof Boolean)) {
                throw new ConfigMerge.ConfigException("existing config.json " + field + " must be a boolean");
            }
        }

        if (map.containsKey("hooks")) {
            final Map<?, ?> hooks = requireObject(map.get("hooks"), "hooks");
            requireAllowedFields(hooks, HOOK_FIELDS, "hooks");
            if (hooks.containsKey("disabledIds")) {
                requireStringList(hooks.get("disabledIds"), "hooks.disabledIds");
            }
            if (hooks.containsKey("denylistedClasses")) {
                requireStringList(hooks.get("denylistedClasses"), "hooks.denylistedClasses");
            }
            if (hooks.containsKey("startup")) {
                final Map<?, ?> startup = requireObject(hooks.get("startup"), "hooks.startup");
                requireAllowedFields(startup, STARTUP_FIELDS, "hooks.startup");
                for (String field : STARTUP_FIELDS) {
                    if (startup.containsKey(field) && !(startup.get(field) instanceof Boolean)) {
                        throw new ConfigMerge.ConfigException(
                                "existing config.json hooks.startup." + field + " must be a boolean");
                    }
                }
            }
        }

        if (map.containsKey("launcher")) {
            final Map<?, ?> launcher = requireObject(map.get("launcher"), "launcher");
            requireAllowedFields(launcher, LAUNCHER_FIELDS, "launcher");
            if (launcher.containsKey("cubismJvm")) {
                final Object cubismJvm = launcher.get("cubismJvm");
                if (!(cubismJvm instanceof String) || !CUBISM_JVMS.contains(cubismJvm)) {
                    throw new ConfigMerge.ConfigException(
                            "existing config.json launcher.cubismJvm is invalid: " + cubismJvm);
                }
            }
            if (launcher.containsKey("gc")) {
                final Object gc = launcher.get("gc");
                if (!(gc instanceof String) || !GC_MODES.contains(gc)) {
                    throw new ConfigMerge.ConfigException("existing config.json launcher.gc is invalid: " + gc);
                }
            }
            if (launcher.containsKey("memoryProfile")) {
                final Object profile = launcher.get("memoryProfile");
                if (!(profile instanceof String) || !MEMORY_PROFILES.contains(profile)) {
                    throw new ConfigMerge.ConfigException(
                            "existing config.json launcher.memoryProfile is invalid: " + profile);
                }
            }
            for (String field : BOOLEAN_LAUNCHER_FIELDS) {
                if (launcher.containsKey(field) && !(launcher.get(field) instanceof Boolean)) {
                    throw new ConfigMerge.ConfigException(
                            "existing config.json launcher." + field + " must be a boolean");
                }
            }
            if (launcher.containsKey("graalVmPath")) {
                final Object path = launcher.get("graalVmPath");
                if (!(path instanceof String) || !validGraalVmPath((String) path)) {
                    throw new ConfigMerge.ConfigException("existing config.json launcher.graalVmPath is invalid");
                }
            }
        }

        if (map.containsKey("guide")) {
            final Map<?, ?> guide = requireObject(map.get("guide"), "guide");
            requireAllowedFields(guide, GUIDE_FIELDS, "guide");
            if (guide.containsKey("showOnStartup") && !(guide.get("showOnStartup") instanceof Boolean)) {
                throw new ConfigMerge.ConfigException("existing config.json guide.showOnStartup must be a boolean");
            }
        }

        if (map.containsKey("textureAtlas")) {
            final Map<?, ?> atlas = requireObject(map.get("textureAtlas"), "textureAtlas");
            requireAllowedFields(atlas, TEXTURE_ATLAS_FIELDS, "textureAtlas");
            if (atlas.containsKey("algorithmId")) {
                final Object algorithm = atlas.get("algorithmId");
                if (algorithm != null && (!(algorithm instanceof String) || ((String) algorithm).isBlank())) {
                    throw new ConfigMerge.ConfigException("existing config.json textureAtlas.algorithmId is invalid");
                }
            }
            if (atlas.containsKey("parallel") && !(atlas.get("parallel") instanceof Boolean)) {
                throw new ConfigMerge.ConfigException("existing config.json textureAtlas.parallel must be a boolean");
            }
        }
    }

    static List<String> requireStringList(Object value, String field) throws ConfigMerge.ConfigException {
        if (!(value instanceof List<?>)) {
            throw new ConfigMerge.ConfigException("existing config.json " + field + " must be an array of strings");
        }
        final List<String> strings = new ArrayList<>();
        for (Object entry : (List<?>) value) {
            if (!(entry instanceof String)) {
                throw new ConfigMerge.ConfigException("existing config.json " + field + " must be an array of strings");
            }
            strings.add((String) entry);
        }
        return strings;
    }

    static Map<String, Object> normalizeToCurrent(Map<String, Object> source) throws ConfigMerge.ConfigException {
        try {
            validateCurrent(source);
            return source;
        } catch (ConfigMerge.ConfigException invalid) {
            // Fall through to tolerant normalization.
        }

        final Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("format", RUNTIME_CONFIG_FORMAT);
        normalized.put("schemaVersion", CURRENT_SCHEMA_VERSION);
        final Object defaultsVersion = source.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD);
        if (defaultsVersion instanceof Long && (Long) defaultsVersion >= 1L) {
            normalized.put(OPTIMIZATION_DEFAULTS_VERSION_FIELD, defaultsVersion);
        }

        final Object worktree = source.get("worktreeId");
        if (worktree instanceof String
                && WORKTREE_ID_PATTERN.matcher((String) worktree).matches()) {
            normalized.put("worktreeId", worktree);
        } else {
            normalized.put("worktreeId", ConfigMerge.WORKTREE_ID);
        }

        final List<String> pluginDirs = stringListOrNull(source.get("pluginDirs"));
        if (pluginDirs == null) {
            normalized.put("pluginDirs", List.of(ConfigMerge.PLUGIN_DIR));
        } else {
            final List<String> safe = new ArrayList<>();
            for (String path : pluginDirs) {
                if (!path.startsWith("/") && !path.startsWith("\\\\") && !path.contains("..")) {
                    safe.add(path);
                }
            }
            normalized.put("pluginDirs", List.copyOf(safe));
        }

        final List<String> disabled = stringListOrNull(source.get("disabledPlugins"));
        if (disabled != null) {
            final List<String> ids = new ArrayList<>();
            for (String id : disabled) {
                if (!id.isEmpty()) {
                    ids.add(id);
                }
            }
            normalized.put("disabledPlugins", List.copyOf(ids));
        }

        final Object logLevel = source.get("logLevel");
        if (logLevel instanceof String && LOG_LEVELS.contains(logLevel)) {
            normalized.put("logLevel", logLevel);
        }
        final Object maxLogStorage = source.get("maxLogStorageMiB");
        if (maxLogStorage instanceof Long && (Long) maxLogStorage >= 1L && (Long) maxLogStorage <= 4_096L) {
            normalized.put("maxLogStorageMiB", maxLogStorage);
        }
        final Object locale = source.get("locale");
        if (locale instanceof String && LOCALES.contains(locale)) {
            normalized.put("locale", locale);
        }
        for (String field : List.of(
                "safeMode",
                "useTextIcon",
                "reduceAutoBackup",
                "meshTriangulationHashFix",
                "atlasTileBbox",
                "atlasCacheReuse",
                "meshTriangulationEdgeIndex",
                "atlasLoading",
                "atlasInteractiveRender",
                "triangulationSpatialIndex",
                "modelOpenAcceleration",
                "runtimeExportAcceleration",
                "meshEditAcceleration",
                "memoryLeakMitigation",
                "psdPassThroughBlend",
                "clipMaskPicker",
                "animationBaking")) {
            if (source.get(field) instanceof Boolean) {
                normalized.put(field, source.get(field));
            }
        }
        if (source.containsKey("diagnostics")) {
            normalized.put("diagnostics", source.get("diagnostics"));
        }

        if (source.get("hooks") instanceof Map<?, ?>) {
            final Map<?, ?> sourceHooks = (Map<?, ?>) source.get("hooks");
            final Map<String, Object> hooks = new LinkedHashMap<>();
            for (String field : List.of("disabledIds", "denylistedClasses")) {
                final List<String> values = stringListOrNull(sourceHooks.get(field));
                if (values != null) {
                    hooks.put(field, List.copyOf(values));
                }
            }
            if (sourceHooks.get("startup") instanceof Map<?, ?>) {
                final Map<?, ?> sourceStartup = (Map<?, ?>) sourceHooks.get("startup");
                final Map<String, Object> startup = new LinkedHashMap<>();
                for (String field : STARTUP_FIELDS) {
                    if (sourceStartup.get(field) instanceof Boolean) {
                        startup.put(field, sourceStartup.get(field));
                    }
                }
                hooks.put("startup", startup);
            }
            normalized.put("hooks", hooks);
        }

        if (source.get("guide") instanceof Map<?, ?> sourceGuide) {
            final Map<String, Object> guide = new LinkedHashMap<>();
            if (sourceGuide.get("showOnStartup") instanceof Boolean showOnStartup) {
                guide.put("showOnStartup", showOnStartup);
            }
            if (!guide.isEmpty()) {
                normalized.put("guide", guide);
            }
        }

        if (source.get("textureAtlas") instanceof Map<?, ?>) {
            final Map<?, ?> sourceAtlas = (Map<?, ?>) source.get("textureAtlas");
            final Map<String, Object> atlas = new LinkedHashMap<>();
            if (sourceAtlas.containsKey("algorithmId")) {
                final Object algorithm = sourceAtlas.get("algorithmId");
                if (algorithm == null || (algorithm instanceof String && !((String) algorithm).isBlank())) {
                    atlas.put("algorithmId", algorithm);
                }
            }
            if (sourceAtlas.get("parallel") instanceof Boolean) {
                atlas.put("parallel", sourceAtlas.get("parallel"));
            }
            normalized.put("textureAtlas", atlas);
        }

        final Map<String, Object> launcher = new LinkedHashMap<>();
        if (source.get("launcher") instanceof Map<?, ?>) {
            final Map<?, ?> sourceLauncher = (Map<?, ?>) source.get("launcher");
            final Object cubismJvm = sourceLauncher.get("cubismJvm");
            if (cubismJvm instanceof String && CUBISM_JVMS.contains(cubismJvm)) {
                launcher.put("cubismJvm", cubismJvm);
            }
            final Object graalVmPath = sourceLauncher.get("graalVmPath");
            if (graalVmPath instanceof String && validGraalVmPath((String) graalVmPath)) {
                launcher.put("graalVmPath", graalVmPath);
            }
            final Object gc = sourceLauncher.get("gc");
            if (gc instanceof String && GC_MODES.contains(gc)) {
                launcher.put("gc", gc);
            }
            final Object profile = sourceLauncher.get("memoryProfile");
            if (profile instanceof String && MEMORY_PROFILES.contains(profile)) {
                launcher.put("memoryProfile", profile);
            }
            for (String field : BOOLEAN_LAUNCHER_FIELDS) {
                if (sourceLauncher.get(field) instanceof Boolean) {
                    launcher.put(field, sourceLauncher.get(field));
                }
            }
        }
        for (String field : LEGACY_ROOT_LAUNCHER_FIELDS) {
            if (!source.containsKey(field) || launcher.containsKey(field)) {
                continue;
            }
            final Object value = source.get(field);
            final boolean valid = "cubismJvm".equals(field)
                    ? value instanceof String && CUBISM_JVMS.contains(value)
                    : value instanceof String && validGraalVmPath((String) value);
            if (valid) {
                launcher.put(field, value);
            }
        }
        if (!launcher.isEmpty()) {
            normalized.put("launcher", launcher);
        }

        validateCurrent(normalized);
        return normalized;
    }

    static boolean migrateOptimizationDefaults(Map<String, Object> document) {
        if (document == null) {
            return false;
        }
        final long version = optimizationDefaultsVersion(document);
        if (version >= CURRENT_OPTIMIZATION_DEFAULTS_VERSION) {
            return false;
        }
        final boolean explicitOff = isExplicitOffPreset(document);
        if (version < V1_OPTIMIZATION_DEFAULTS_VERSION && !explicitOff && !hasEnabledOptimization(document)) {
            return false;
        }
        final Map<String, Object> launcher = mutableLauncher(document);
        if (explicitOff) {
            for (String field : ROOT_OPTIMIZATION_FIELDS) {
                if (!(document.get(field) instanceof Boolean)) {
                    document.put(field, Boolean.FALSE);
                }
            }
            for (String field : BOOLEAN_LAUNCHER_FIELDS) {
                if (!"zgc".equals(field) && !(launcher.get(field) instanceof Boolean)) {
                    launcher.put(field, Boolean.FALSE);
                }
            }
        } else if (version == V1_OPTIMIZATION_DEFAULTS_VERSION) {
            promoteLauncherFieldIfFalse(launcher, MESA_GL_THREAD_FIELD);
        } else {
            for (String field : LEGACY_PROMOTED_DEFAULT_OFF_FIELDS) {
                promoteLauncherFieldIfFalse(launcher, field);
            }
        }
        if (!launcher.isEmpty()) {
            document.put("launcher", launcher);
        }
        document.put(OPTIMIZATION_DEFAULTS_VERSION_FIELD, CURRENT_OPTIMIZATION_DEFAULTS_VERSION);
        return true;
    }

    private static boolean validGraalVmPath(String path) {
        return !path.isBlank() && path.length() <= 4_096 && path.chars().noneMatch(character -> character < 0x20);
    }

    private static List<String> stringListOrNull(Object value) {
        if (!(value instanceof List<?>)) {
            return null;
        }
        final List<String> strings = new ArrayList<>();
        for (Object entry : (List<?>) value) {
            if (!(entry instanceof String)) {
                return null;
            }
            strings.add((String) entry);
        }
        return strings;
    }

    private static Map<?, ?> requireObject(Object value, String field) throws ConfigMerge.ConfigException {
        if (!(value instanceof Map<?, ?>)) {
            throw new ConfigMerge.ConfigException("existing config.json " + field + " must be an object");
        }
        return (Map<?, ?>) value;
    }

    private static void requireAllowedFields(Map<?, ?> map, Set<String> allowed, String field)
            throws ConfigMerge.ConfigException {
        for (Object key : map.keySet()) {
            if (!(key instanceof String) || !allowed.contains(key)) {
                throw new ConfigMerge.ConfigException(
                        "existing config.json " + field + " contains an unsupported field: " + key);
            }
        }
    }

    private static long optimizationDefaultsVersion(Map<String, Object> document) {
        final Object raw = document.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD);
        if (!(raw instanceof Long)) {
            return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION;
        }
        final long version = (Long) raw;
        return version < V1_OPTIMIZATION_DEFAULTS_VERSION ? UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION : version;
    }

    private static void promoteLauncherFieldIfFalse(Map<String, Object> launcher, String field) {
        if (Boolean.FALSE.equals(launcher.get(field))) {
            launcher.put(field, Boolean.TRUE);
        }
    }

    private static Map<String, Object> mutableLauncher(Map<String, Object> document) {
        final Map<String, Object> launcher = new LinkedHashMap<>();
        if (document.get("launcher") instanceof Map<?, ?> existing) {
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() instanceof String key) {
                    launcher.put(key, entry.getValue());
                }
            }
        }
        return launcher;
    }

    private static boolean hasEnabledOptimization(Map<String, Object> document) {
        for (String field : ROOT_OPTIMIZATION_FIELDS) {
            if (Boolean.TRUE.equals(document.get(field))) {
                return true;
            }
        }
        if (document.get("launcher") instanceof Map<?, ?> launcher) {
            for (String field : BOOLEAN_LAUNCHER_FIELDS) {
                if (!"zgc".equals(field) && Boolean.TRUE.equals(launcher.get(field))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isExplicitOffPreset(Map<String, Object> document) {
        if (!Boolean.FALSE.equals(document.get("atlasLoading"))) {
            return false;
        }
        if (!(document.get("launcher") instanceof Map<?, ?> launcher)
                || !Boolean.FALSE.equals(launcher.get("modelUpdateSkip"))) {
            return false;
        }
        return !hasEnabledOptimization(document);
    }
}
