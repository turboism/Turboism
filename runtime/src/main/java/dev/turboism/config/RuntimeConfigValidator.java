package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.schema.AbstractJsonValidator;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.sdk.runtime.RuntimeSettings;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Validator for turboism.runtime.config v1.
 */
public final class RuntimeConfigValidator extends AbstractJsonValidator {

    /** Root schema field marking the legacy optimization defaults migration epoch. */
    public static final String OPTIMIZATION_DEFAULTS_VERSION_FIELD =
            RuntimeConfigKeys.OPTIMIZATION_DEFAULTS_VERSION_FIELD;

    /** Document schema version this validator accepts. */
    private static final int SCHEMA_VERSION = 1;
    /** Worktree identifiers are lowercase, dash-separated, and 3 to 64 characters long. */
    private static final String WORKTREE_ID_PATTERN_BODY = "[a-z][a-z0-9-]{2,63}";

    private static final String WORKTREE_ID_PATTERN = "^" + WORKTREE_ID_PATTERN_BODY + "$";
    /** Largest accepted persisted GraalVM home path. */
    private static final int MAX_GRAAL_VM_PATH_LENGTH = 4096;
    /** Lowest printable character code; lower codes are control characters. */
    private static final char MIN_PRINTABLE_CHARACTER = 0x20;
    /** Lowest accepted optimization defaults migration epoch. */
    private static final int MIN_OPTIMIZATION_DEFAULTS_VERSION = 1;

    /**
     * Root-level fields that are not native optimizations. The rest of the root booleans come from
     * {@link OptimizationCatalog#rootFieldNames()}, so a new persisted optimization cannot be
     * accepted at the root without also being declared there.
     */
    private static final Set<String> RUNTIME_FIELDS = Set.of(
            RuntimeConfigKeys.WORKTREE_ID,
            RuntimeConfigKeys.PLUGIN_DIRS,
            RuntimeConfigKeys.DISABLED_PLUGINS,
            RuntimeConfigKeys.LOG_LEVEL,
            RuntimeConfigKeys.MAX_LOG_STORAGE_MIB,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD,
            RuntimeConfigKeys.LOCALE,
            RuntimeConfigKeys.USE_TEXT_ICON,
            RuntimeConfigKeys.WRITE_CONFIG_TO_PROJECT_FILE,
            RuntimeConfigKeys.USE_STANDALONE_FORMAT,
            RuntimeConfigKeys.SAFE_MODE,
            RuntimeConfigKeys.DIAGNOSTICS,
            RuntimeConfigKeys.HOOKS,
            RuntimeConfigKeys.GUIDE,
            RuntimeConfigKeys.LAUNCHER,
            RuntimeConfigKeys.TEXTURE_ATLAS,
            RuntimeConfigKeys.REDUCE_AUTO_BACKUP);

    private static final Set<String> ALLOWED_FIELDS = allowedFields();
    private static final Set<String> ALLOWED_LOG_LEVELS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL");
    private static final Set<String> ALLOWED_LOCALES = Set.of("system", "en", "ja", "ko", "zh-Hans", "zh-Hant");

    /**
     * True when the value is one of the accepted persisted/configured locale choices.
     *
     * @param value the value
     * @return {@code true} if is allowed locale
     */
    public static boolean isAllowedLocale(final String value) {
        return ALLOWED_LOCALES.contains(value);
    }

    private static final Set<String> ALLOWED_HOOK_FIELDS =
            Set.of(RuntimeConfigKeys.DISABLED_IDS, RuntimeConfigKeys.DENYLISTED_CLASSES, RuntimeConfigKeys.STARTUP);
    private static final Set<String> ALLOWED_STARTUP_FIELDS = Set.of(
            RuntimeConfigKeys.SKIP_UPDATE_CHECK,
            RuntimeConfigKeys.SKIP_SPLASH,
            RuntimeConfigKeys.SKIP_INFORMATION,
            RuntimeConfigKeys.SEPARATE_EXPORT_SAVE_DIRECTORY);
    private static final Set<String> ALLOWED_GUIDE_FIELDS = Set.of(RuntimeConfigKeys.SHOW_ON_STARTUP);
    /**
     * Launcher fields that are not native optimizations. Each carries its own value shape and
     * diagnostic code, so they stay outside the catalogue.
     */
    private static final Set<String> NON_OPTIMIZATION_LAUNCHER_FIELDS = Set.of(
            RuntimeConfigKeys.CUBISM_JVM,
            RuntimeConfigKeys.GRAAL_VM_PATH,
            RuntimeConfigKeys.GC,
            RuntimeConfigKeys.ZGC,
            RuntimeConfigKeys.MEMORY_PROFILE);

    private static final Set<String> ALLOWED_LAUNCHER_FIELDS = allowedLauncherFields();
    private static final Set<String> ALLOWED_CUBISM_JVMS = Set.of("graalvm", "bundled");
    private static final Set<String> ALLOWED_GCS = Set.of("g1", "zgc", "shenandoah");
    private static final Set<String> ALLOWED_MEMORY_PROFILES = Set.of("system", "balanced4g", "balanced4gFastSoft");

    /**
     * True when the value is one of the accepted persisted GC choices.
     *
     * @param value the value
     * @return {@code true} if is allowed gc
     */
    public static boolean isAllowedGc(final String value) {
        return ALLOWED_GCS.contains(value);
    }

    /**
     * True when the value is one of the accepted persisted memory-profile choices.
     *
     * @param value the value
     * @return {@code true} if is allowed memory profile
     */
    public static boolean isAllowedMemoryProfile(final String value) {
        return ALLOWED_MEMORY_PROFILES.contains(value);
    }

    private static final Set<String> ALLOWED_TEXTURE_ATLAS_FIELDS =
            Set.of(RuntimeConfigKeys.ALGORITHM_ID, RuntimeConfigKeys.PARALLEL);
    private static final Set<String> BOOLEAN_LAUNCHER_FIELDS =
            Set.copyOf(OptimizationCatalog.booleanLauncherFieldNames());

    private static Set<String> allowedFields() {
        final Set<String> fields = new LinkedHashSet<>(RUNTIME_FIELDS);
        fields.addAll(OptimizationCatalog.rootFieldNames());
        return Set.copyOf(fields);
    }

    private static Set<String> allowedLauncherFields() {
        final Set<String> fields = new LinkedHashSet<>(NON_OPTIMIZATION_LAUNCHER_FIELDS);
        fields.addAll(OptimizationCatalog.launcherFieldNames());
        return Set.copyOf(fields);
    }

    /** Creates a new {@code RuntimeConfigValidator} instance. */
    public RuntimeConfigValidator() {
        super(RuntimeConfigKeys.FORMAT, "RUNTIME_CONFIG", SCHEMA_VERSION, ALLOWED_FIELDS);
    }

    @Override
    public List<SchemaValidationError> validate(JsonNode node) {
        return validate(node, "");
    }

    /**
     * Read-mode validation: an unsupported persisted {@code locale} or
     * {@code launcher.memoryProfile} is tolerated (the caller treats that one
     * field as absent and emits a structured diagnostic) while every other
     * malformed/unsafe config failure stays fail-closed. Writes keep
     * {@link #validate} strict.
     *
     * @param node the node
     * @param source the source
     * @return the validate for read
     */
    public List<SchemaValidationError> validateForRead(JsonNode node, String source) {
        return validate(node, source, true);
    }

    @Override
    public List<SchemaValidationError> validate(JsonNode node, String source) {
        return validate(node, source, false);
    }

    private List<SchemaValidationError> validate(
            final JsonNode node, final String source, final boolean tolerateUnsupportedChoices) {
        List<SchemaValidationError> errors = new ArrayList<>(validateRoot(node, source));
        requireStringField(node, RuntimeConfigKeys.WORKTREE_ID, "RUNTIME_CONFIG_MISSING", errors, source);

        if (node.has(RuntimeConfigKeys.WORKTREE_ID)
                && !node.get(RuntimeConfigKeys.WORKTREE_ID).isNull()) {
            String id = node.get(RuntimeConfigKeys.WORKTREE_ID).asText("");
            if (!id.matches(WORKTREE_ID_PATTERN)) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_WORKTREE_ID",
                        RuntimeConfigKeys.WORKTREE_ID + " does not match pattern " + WORKTREE_ID_PATTERN_BODY + ": "
                                + id,
                        RuntimeConfigKeys.WORKTREE_ID,
                        source));
            }
        }

        if (node.has(RuntimeConfigKeys.LOG_LEVEL)
                && !node.get(RuntimeConfigKeys.LOG_LEVEL).isNull()) {
            String level = node.get(RuntimeConfigKeys.LOG_LEVEL).asText("");
            if (!ALLOWED_LOG_LEVELS.contains(level)) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_LOG_LEVEL",
                        RuntimeConfigKeys.LOG_LEVEL + " must be one of " + ALLOWED_LOG_LEVELS + ": " + level,
                        RuntimeConfigKeys.LOG_LEVEL,
                        source));
            }
        }

        if (node.has(RuntimeConfigKeys.MAX_LOG_STORAGE_MIB)) {
            final JsonNode value = node.get(RuntimeConfigKeys.MAX_LOG_STORAGE_MIB);
            if (value == null || !value.isIntegralNumber()) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_TYPE",
                        RuntimeConfigKeys.MAX_LOG_STORAGE_MIB + " must be an integer",
                        RuntimeConfigKeys.MAX_LOG_STORAGE_MIB,
                        source));
            } else if (!value.canConvertToInt()
                    || value.intValue() < RuntimeSettings.MIN_MAX_LOG_STORAGE_MIB
                    || value.intValue() > RuntimeSettings.MAX_MAX_LOG_STORAGE_MIB) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_LOG_STORAGE_LIMIT",
                        RuntimeConfigKeys.MAX_LOG_STORAGE_MIB + " must be between "
                                + RuntimeSettings.MIN_MAX_LOG_STORAGE_MIB + " and "
                                + RuntimeSettings.MAX_MAX_LOG_STORAGE_MIB,
                        RuntimeConfigKeys.MAX_LOG_STORAGE_MIB,
                        source));
            }
        }

        if (node.has(OPTIMIZATION_DEFAULTS_VERSION_FIELD)) {
            final JsonNode defaultsVersion = node.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD);
            if (defaultsVersion == null
                    || !defaultsVersion.isIntegralNumber()
                    || !defaultsVersion.canConvertToInt()
                    || defaultsVersion.intValue() < MIN_OPTIMIZATION_DEFAULTS_VERSION) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_TYPE",
                        OPTIMIZATION_DEFAULTS_VERSION_FIELD + " must be a positive integer",
                        OPTIMIZATION_DEFAULTS_VERSION_FIELD,
                        source));
            }
        }

        if (node.has(RuntimeConfigKeys.LOCALE)
                && (!node.get(RuntimeConfigKeys.LOCALE).isTextual()
                        || !ALLOWED_LOCALES.contains(
                                node.get(RuntimeConfigKeys.LOCALE).asText()))) {
            if (!tolerateUnsupportedChoices) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_LOCALE",
                        RuntimeConfigKeys.LOCALE + " must be one of " + ALLOWED_LOCALES,
                        RuntimeConfigKeys.LOCALE,
                        source));
            }
        }

        if (node.has(RuntimeConfigKeys.PLUGIN_DIRS)) {
            final JsonNode directories = node.get(RuntimeConfigKeys.PLUGIN_DIRS);
            if (directories == null || !directories.isArray() || !allTextual(directories)) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_TYPE",
                        RuntimeConfigKeys.PLUGIN_DIRS + " must be an array of strings",
                        RuntimeConfigKeys.PLUGIN_DIRS,
                        source));
            } else {
                directories.forEach(dir -> {
                    String path = dir.asText();
                    if (path.startsWith("/") || path.contains("..") || path.startsWith("\\\\")) {
                        errors.add(error(
                                "RUNTIME_CONFIG_BAD_PLUGIN_DIR",
                                RuntimeConfigKeys.PLUGIN_DIRS + " must be relative paths without ..: " + path,
                                RuntimeConfigKeys.PLUGIN_DIRS_ELEMENT_PATH,
                                source));
                    }
                });
            }
        }

        validateStringArray(
                node, RuntimeConfigKeys.DISABLED_PLUGINS, RuntimeConfigKeys.DISABLED_PLUGINS, errors, source);

        validateOptionalBoolean(node, RuntimeConfigKeys.SAFE_MODE, errors, source);
        validateOptionalBoolean(node, RuntimeConfigKeys.USE_TEXT_ICON, errors, source);
        validateOptionalBoolean(node, RuntimeConfigKeys.WRITE_CONFIG_TO_PROJECT_FILE, errors, source);
        validateOptionalBoolean(node, RuntimeConfigKeys.USE_STANDALONE_FORMAT, errors, source);
        validateOptionalBoolean(node, RuntimeConfigKeys.REDUCE_AUTO_BACKUP, errors, source);
        for (final String rootField : OptimizationCatalog.rootFieldNames()) {
            validateOptionalBoolean(node, rootField, errors, source);
        }
        validateHooks(node, errors, source);
        validateGuide(node, errors, source);
        validateLauncher(node, errors, source, tolerateUnsupportedChoices);
        validateTextureAtlas(node, errors, source);

        return errors;
    }

    /** Builds the dotted diagnostic path of one nested field. */
    private static String childPath(final String parent, final String field) {
        return parent + "." + field;
    }

    /**
     * Validates the runtime-owned texture-atlas automatic-layout selection:
     * {@code algorithmId} must be textual or null (null is the native default) and
     * {@code parallel} must be boolean when present.
     */
    private void validateTextureAtlas(
            final JsonNode root, final List<SchemaValidationError> errors, final String source) {
        if (!root.has(RuntimeConfigKeys.TEXTURE_ATLAS)) return;
        final JsonNode textureAtlas = root.get(RuntimeConfigKeys.TEXTURE_ATLAS);
        if (textureAtlas == null || !textureAtlas.isObject()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.TEXTURE_ATLAS + " must be an object",
                    RuntimeConfigKeys.TEXTURE_ATLAS,
                    source));
            return;
        }
        textureAtlas.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_TEXTURE_ATLAS_FIELDS.contains(field)) {
                errors.add(error(
                        "RUNTIME_CONFIG_UNKNOWN_FIELD",
                        "Unknown " + RuntimeConfigKeys.TEXTURE_ATLAS + " field: " + field,
                        childPath(RuntimeConfigKeys.TEXTURE_ATLAS, field),
                        source));
            }
        });
        if (textureAtlas.has(RuntimeConfigKeys.ALGORITHM_ID)) {
            final JsonNode algorithmId = textureAtlas.get(RuntimeConfigKeys.ALGORITHM_ID);
            if (algorithmId != null
                    && !algorithmId.isNull()
                    && (!algorithmId.isTextual() || algorithmId.asText().isBlank())) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_TYPE",
                        RuntimeConfigKeys.TEXTURE_ATLAS_ALGORITHM_ID_PATH + " must be a non-blank string or null",
                        RuntimeConfigKeys.TEXTURE_ATLAS_ALGORITHM_ID_PATH,
                        source));
            }
        }
        if (textureAtlas.has(RuntimeConfigKeys.PARALLEL)
                && !textureAtlas.get(RuntimeConfigKeys.PARALLEL).isBoolean()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.TEXTURE_ATLAS_PARALLEL_PATH + " must be a boolean",
                    RuntimeConfigKeys.TEXTURE_ATLAS_PARALLEL_PATH,
                    source));
        }
    }

    private void validateGuide(final JsonNode root, final List<SchemaValidationError> errors, final String source) {
        if (!root.has(RuntimeConfigKeys.GUIDE)) return;
        final JsonNode guide = root.get(RuntimeConfigKeys.GUIDE);
        if (guide == null || !guide.isObject()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.GUIDE + " must be an object",
                    RuntimeConfigKeys.GUIDE,
                    source));
            return;
        }
        guide.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_GUIDE_FIELDS.contains(field)) {
                errors.add(error(
                        "RUNTIME_CONFIG_UNKNOWN_FIELD",
                        "Unknown " + RuntimeConfigKeys.GUIDE + " field: " + field,
                        childPath(RuntimeConfigKeys.GUIDE, field),
                        source));
            }
        });
        validateOptionalBoolean(
                guide, RuntimeConfigKeys.SHOW_ON_STARTUP, RuntimeConfigKeys.GUIDE_SHOW_ON_STARTUP_PATH, errors, source);
    }

    private void validateLauncher(
            final JsonNode root,
            final List<SchemaValidationError> errors,
            final String source,
            final boolean tolerateUnsupportedChoices) {
        if (!root.has(RuntimeConfigKeys.LAUNCHER)) return;
        final JsonNode launcher = root.get(RuntimeConfigKeys.LAUNCHER);
        if (launcher == null || !launcher.isObject()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.LAUNCHER + " must be an object",
                    RuntimeConfigKeys.LAUNCHER,
                    source));
            return;
        }
        launcher.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_LAUNCHER_FIELDS.contains(field)) {
                errors.add(error(
                        "RUNTIME_CONFIG_UNKNOWN_FIELD",
                        "Unknown " + RuntimeConfigKeys.LAUNCHER + " field: " + field,
                        childPath(RuntimeConfigKeys.LAUNCHER, field),
                        source));
            }
        });
        if (launcher.has(RuntimeConfigKeys.CUBISM_JVM)
                && (!launcher.get(RuntimeConfigKeys.CUBISM_JVM).isTextual()
                        || !ALLOWED_CUBISM_JVMS.contains(
                                launcher.get(RuntimeConfigKeys.CUBISM_JVM).asText()))) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_CUBISM_JVM",
                    RuntimeConfigKeys.LAUNCHER_CUBISM_JVM_PATH + " must be one of " + ALLOWED_CUBISM_JVMS,
                    RuntimeConfigKeys.LAUNCHER_CUBISM_JVM_PATH,
                    source));
        }
        if (launcher.has(RuntimeConfigKeys.GC)
                && !tolerateUnsupportedChoices
                && (!launcher.get(RuntimeConfigKeys.GC).isTextual()
                        || !ALLOWED_GCS.contains(
                                launcher.get(RuntimeConfigKeys.GC).asText()))) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_GC",
                    RuntimeConfigKeys.LAUNCHER_GC_PATH + " must be one of " + ALLOWED_GCS,
                    RuntimeConfigKeys.LAUNCHER_GC_PATH,
                    source));
        }
        if (launcher.has(RuntimeConfigKeys.ZGC)
                && !launcher.get(RuntimeConfigKeys.ZGC).isBoolean()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_ZGC",
                    RuntimeConfigKeys.LAUNCHER_ZGC_PATH + " must be a boolean",
                    RuntimeConfigKeys.LAUNCHER_ZGC_PATH,
                    source));
        }
        // Like the top-level locale, an unsupported persisted memory profile is
        // tolerated on read (dropped by the repository with a diagnostic) but
        // stays a strict error for writes.
        if (launcher.has(RuntimeConfigKeys.MEMORY_PROFILE)
                && !tolerateUnsupportedChoices
                && (!launcher.get(RuntimeConfigKeys.MEMORY_PROFILE).isTextual()
                        || !ALLOWED_MEMORY_PROFILES.contains(
                                launcher.get(RuntimeConfigKeys.MEMORY_PROFILE).asText()))) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_MEMORY_PROFILE",
                    RuntimeConfigKeys.LAUNCHER_MEMORY_PROFILE_PATH + " must be one of " + ALLOWED_MEMORY_PROFILES,
                    RuntimeConfigKeys.LAUNCHER_MEMORY_PROFILE_PATH,
                    source));
        }
        for (final String field : BOOLEAN_LAUNCHER_FIELDS) {
            if (launcher.has(field) && !launcher.get(field).isBoolean()) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_LAUNCHER_BOOLEAN",
                        childPath(RuntimeConfigKeys.LAUNCHER, field) + " must be a boolean",
                        childPath(RuntimeConfigKeys.LAUNCHER, field),
                        source));
            }
        }
        if (launcher.has(RuntimeConfigKeys.GRAAL_VM_PATH)) {
            final JsonNode value = launcher.get(RuntimeConfigKeys.GRAAL_VM_PATH);
            if (!value.isTextual()
                    || value.asText().isBlank()
                    || value.asText().length() > MAX_GRAAL_VM_PATH_LENGTH
                    || value.asText().chars().anyMatch(character -> character < MIN_PRINTABLE_CHARACTER)) {
                errors.add(error(
                        "RUNTIME_CONFIG_BAD_GRAALVM_PATH",
                        RuntimeConfigKeys.LAUNCHER_GRAAL_VM_PATH + " must be a non-blank path of at most "
                                + MAX_GRAAL_VM_PATH_LENGTH + " characters",
                        RuntimeConfigKeys.LAUNCHER_GRAAL_VM_PATH,
                        source));
            }
        }
    }

    private void validateHooks(final JsonNode root, final List<SchemaValidationError> errors, final String source) {
        if (!root.has(RuntimeConfigKeys.HOOKS)) {
            return;
        }
        final JsonNode hooks = root.get(RuntimeConfigKeys.HOOKS);
        if (hooks == null || !hooks.isObject()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.HOOKS + " must be an object",
                    RuntimeConfigKeys.HOOKS,
                    source));
            return;
        }
        hooks.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_HOOK_FIELDS.contains(field)) {
                errors.add(error(
                        "RUNTIME_CONFIG_UNKNOWN_FIELD",
                        "Unknown " + RuntimeConfigKeys.HOOKS + " field: " + field,
                        childPath(RuntimeConfigKeys.HOOKS, field),
                        source));
            }
        });
        validateStringArray(
                hooks, RuntimeConfigKeys.DISABLED_IDS, RuntimeConfigKeys.HOOKS_DISABLED_IDS_PATH, errors, source);
        validateStringArray(
                hooks,
                RuntimeConfigKeys.DENYLISTED_CLASSES,
                RuntimeConfigKeys.HOOKS_DENYLISTED_CLASSES_PATH,
                errors,
                source);
        if (!hooks.has(RuntimeConfigKeys.STARTUP)) {
            return;
        }
        final JsonNode startup = hooks.get(RuntimeConfigKeys.STARTUP);
        if (startup == null || !startup.isObject()) {
            errors.add(error(
                    "RUNTIME_CONFIG_BAD_TYPE",
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH + " must be an object",
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH,
                    source));
            return;
        }
        startup.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_STARTUP_FIELDS.contains(field)) {
                errors.add(error(
                        "RUNTIME_CONFIG_UNKNOWN_FIELD",
                        "Unknown " + RuntimeConfigKeys.HOOKS_STARTUP_PATH + " field: " + field,
                        childPath(RuntimeConfigKeys.HOOKS_STARTUP_PATH, field),
                        source));
            }
        });
        for (String field : ALLOWED_STARTUP_FIELDS) {
            validateOptionalBoolean(
                    startup, field, childPath(RuntimeConfigKeys.HOOKS_STARTUP_PATH, field), errors, source);
        }
    }

    private void validateOptionalBoolean(
            final JsonNode node, final String field, final List<SchemaValidationError> errors, final String source) {
        validateOptionalBoolean(node, field, field, errors, source);
    }

    private void validateOptionalBoolean(
            final JsonNode node,
            final String field,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        if (node.has(field) && !node.get(field).isBoolean()) {
            errors.add(error("RUNTIME_CONFIG_BAD_TYPE", path + " must be a boolean", path, source));
        }
    }

    private void validateStringArray(
            final JsonNode node,
            final String field,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        if (!node.has(field)) {
            return;
        }
        final JsonNode value = node.get(field);
        if (!value.isArray() || !allTextual(value)) {
            errors.add(error("RUNTIME_CONFIG_BAD_TYPE", path + " must be an array of strings", path, source));
        }
    }

    private static boolean allTextual(final JsonNode array) {
        for (JsonNode value : array) {
            if (!value.isTextual()) {
                return false;
            }
        }
        return true;
    }
}
