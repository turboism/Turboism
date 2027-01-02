package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.runtime.env.ProtonEnvironment;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/** Canonical field definitions and immutable startup snapshot for the entire Performance page. */
public final class PerformanceSettingsConfig {
    /** Existing global paths are retained so old launchers and configuration files remain compatible. */
    public enum Field {
        /** Model update skip. */
        MODEL_UPDATE_SKIP("modelUpdateSkip", true),
        /** Incremental update. */
        INCREMENTAL_UPDATE("incrementalUpdate", true),
        /** Incremental update affecters. */
        INCREMENTAL_UPDATE_AFFECTERS("incrementalUpdateAffecters", true),
        /** Uniform location cache. */
        UNIFORM_LOCATION_CACHE("uniformLocationCache", true),
        /** Upload elision. */
        UPLOAD_ELISION("uploadElision", true),
        /** Mesh setup elision. */
        MESH_SETUP_ELISION("meshSetupElision", true),
        /** Input path elision. */
        INPUT_PATH_ELISION("inputPathElision", true),
        /** Mesa gl thread. */
        MESA_GL_THREAD("mesaGlThread", true),
        /** Async readback. */
        ASYNC_READBACK("asyncReadback", true),
        /** Mesh interpolation. */
        MESH_INTERPOLATION("meshInterpolation", true),
        /** Shader uniform. */
        SHADER_UNIFORM("shaderUniform", true),
        /** Matrix scratch. */
        MATRIX_SCRATCH("matrixScratch", true),
        /** Image archive reuse. */
        IMAGE_ARCHIVE_REUSE("imageArchiveReuse", true),
        /** Float array parse cache. */
        FLOAT_ARRAY_PARSE_CACHE("floatArrayParseCache", true),
        /** Texture upload preparation. */
        TEXTURE_UPLOAD_PREPARATION("textureUploadPreparation", true),
        /** Warp position projection. */
        WARP_POSITION_PROJECTION("warpPositionProjection", true),
        /** Reinit pair elision. */
        REINIT_PAIR_ELISION("reinitPairElision", true),
        /** Clip mask deduplication. */
        CLIP_MASK_DEDUPLICATION("clipMaskDeduplication", true),
        /** Clip mask scissor clear. */
        CLIP_MASK_SCISSOR_CLEAR("clipMaskScissorClear", true),
        /** Extended interpolation incremental setup. */
        EXTENDED_INTERPOLATION_INCREMENTAL_SETUP("extendedInterpolationIncrementalSetup", true),
        /** Model instance coalesce. */
        MODEL_INSTANCE_COALESCE("modelInstanceCoalesce", true),
        /** Inspector property bypass. */
        INSPECTOR_PROPERTY_BYPASS("inspectorPropertyBypass", true),
        /** Extended interpolation sibling elision. */
        EXTENDED_INTERPOLATION_SIBLING_ELISION("extendedInterpolationSiblingElision", true),
        /** Warp grid interpolation. */
        WARP_GRID_INTERPOLATION("warpGridInterpolation", true),
        /** Warp normal point elision. */
        WARP_NORMAL_POINT_ELISION("warpNormalPointElision", true),
        /** Camera matrix cache. */
        CAMERA_MATRIX_CACHE("cameraMatrixCache", true),
        /** Render pass traversal. */
        RENDER_PASS_TRAVERSAL("renderPassTraversal", true),
        /** Mesh hit test. */
        MESH_HIT_TEST("meshHitTest", true),
        /** Scene handler cache. */
        SCENE_HANDLER_CACHE("sceneHandlerCache", true),
        /** Cursor validation elision. */
        CURSOR_VALIDATION_ELISION("cursorValidationElision", true),
        /** Parameter row repaint. */
        PARAMETER_ROW_REPAINT("parameterRowRepaint", true),
        /** Clip mask picker. */
        CLIP_MASK_PICKER("clipMaskPicker", false),
        /** Animation baking. */
        ANIMATION_BAKING("animationBaking", false),
        /** Warp deform edit acceleration. */
        WARP_DEFORM_EDIT_ACCELERATION("warpDeformEditAcceleration", true),
        /** Mesh triangulation hash. */
        MESH_TRIANGULATION_HASH("meshTriangulationHashFix", false),
        /** Triangulation edge index. */
        TRIANGULATION_EDGE_INDEX("meshTriangulationEdgeIndex", false),
        /** Atlas tile bbox. */
        ATLAS_TILE_BBOX("atlasTileBbox", false),
        /** Atlas cache reuse. */
        ATLAS_CACHE_REUSE("atlasCacheReuse", false),
        /** Atlas loading. */
        ATLAS_LOADING("atlasLoading", false),
        /** Atlas interactive render. */
        ATLAS_INTERACTIVE_RENDER("atlasInteractiveRender", false),
        /** Triangulation spatial index. */
        TRIANGULATION_SPATIAL_INDEX("triangulationSpatialIndex", false),
        /** Mesh edit acceleration. */
        MESH_EDIT_ACCELERATION("meshEditAcceleration", false),
        /** Model open acceleration. */
        MODEL_OPEN_ACCELERATION("modelOpenAcceleration", false),
        /** Runtime export acceleration. */
        RUNTIME_EXPORT_ACCELERATION("runtimeExportAcceleration", false),
        /** Memory leak mitigation. */
        MEMORY_LEAK_MITIGATION("memoryLeakMitigation", false),
        /** Psd pass through blend. */
        PSD_PASS_THROUGH_BLEND("psdPassThroughBlend", false),
        /** Cubism jvm. */
        CUBISM_JVM("cubismJvm", true, "bundled"),
        /** Graal vm path. */
        GRAAL_VM_PATH("graalVmPath", true, ""),
        /** Reduce auto backup. */
        REDUCE_AUTO_BACKUP("reduceAutoBackup", false, "false"),
        /** Gc. */
        GC("gc", true, "g1"),
        /** Memory profile. */
        MEMORY_PROFILE("memoryProfile", true, "system");

        private final String key;
        private final boolean launcher;
        private final String defaultValue;

        Field(String key, boolean launcher) {
            this(key, launcher, "");
        }

        Field(String key, boolean launcher, String defaultValue) {
            this.key = key;
            this.launcher = launcher;
            this.defaultValue = defaultValue;
        }

        /**
         * Existing JSON field name.
         *
         * @return the key
         */
        public String key() {
            return key;
        }
        /**
         * Whether this field is nested in launcher.
         *
         * @return {@code true} if launcher succeeds
         */
        public boolean launcher() {
            return launcher;
        }
        /**
         * Whether this is one of the native optimization switches.
         *
         * @return {@code true} if native optimization succeeds
         */
        public boolean nativeOptimization() {
            return switch (this) {
                case CUBISM_JVM, GRAAL_VM_PATH, REDUCE_AUTO_BACKUP, GC, MEMORY_PROFILE -> false;
                default -> true;
            };
        }
        /**
         * Whether this field stores a boolean.
         *
         * @return {@code true} if boolean value succeeds
         */
        public boolean booleanValue() {
            return nativeOptimization() || this == REDUCE_AUTO_BACKUP;
        }
        /**
         * Platform default used only when the user has not made an explicit choice.
         *
         * @param proton whether proton is enabled
         * @return the default value
         */
        public String defaultValue(boolean proton) {
            if (nativeOptimization()) {
                return Boolean.toString(OptimizationCatalog.isDefaultEnabled(OptimizationCatalog.requireByKey(key)));
            }
            return defaultValue;
        }
        /**
         * Looks up a supported performance field.
         *
         * @param key the key
         * @return the for key
         */
        public static Field forKey(String key) {
            for (Field field : values()) if (field.key.equals(key)) return field;
            throw new IllegalArgumentException("Unknown performance setting: " + key);
        }
    }

    /**
     * Root field marking the optimization defaults migration epoch, preventing re-promotion after
     * later explicit user opt-outs.
     */
    public static final String OPTIMIZATION_DEFAULTS_VERSION_FIELD =
            RuntimeConfigValidator.OPTIMIZATION_DEFAULTS_VERSION_FIELD;

    private static final int UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION = 0;
    private static final int V1_OPTIMIZATION_DEFAULTS_VERSION = 1;
    private static final int V2_OPTIMIZATION_DEFAULTS_VERSION = 2;

    /** Current optimization defaults migration epoch written to migrated and fresh configs. */
    public static final int CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 3;

    private static final String LAUNCHER_FIELD = "launcher";

    /**
     * Source reported for every field when {@code config.json} could not be read: native
     * optimizations fall back to off, and the bootstrap plan reports that fallback as its own
     * refusal reason instead of a preference the user never set.
     */
    public static final String SOURCE_INVALID_CONFIG = "invalid-config";

    /**
     * Startup request and its source, separate from the subsequently edited saved value.
     *
     * @param value the value
     * @param source the source
     */
    public record Value(String value, String source) {}

    private final Map<Field, Value> values;

    private PerformanceSettingsConfig(Map<Field, Value> values) {
        this.values = Map.copyOf(values);
    }

    /**
     * Reads all fields once without creating a missing global file. Invalid files disable native optimizations.
     *
     * @param home the home
     * @param diagnostic the diagnostic
     * @return the load
     */
    public static PerformanceSettingsConfig load(Path home, Consumer<String> diagnostic) {
        JsonNode root = JsonNodeFactory.instance.objectNode();
        boolean valid = true;
        if (home != null && Files.exists(home.resolve("config.json"), LinkOption.NOFOLLOW_LINKS)) {
            RuntimeConfigRepository repository = new RuntimeConfigRepository(home, diagnostic);
            try {
                root = repository.read();
                if (root instanceof ObjectNode rootObject && needsLegacyDefaultsMigration(rootObject)) {
                    root = persistLegacyDefaultsMigration(repository, rootObject);
                }
            } catch (RuntimeException failure) {
                valid = false;
                diagnostic.accept("PERFORMANCE_CONFIG_INVALID");
            }
        }
        boolean proton = ProtonEnvironment.underWineOrProton();
        Map<Field, Value> values = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            JsonNode node = (field.launcher ? root.path(LAUNCHER_FIELD) : root).get(field.key);
            if (node == null && field == Field.GC) {
                node = root.path(LAUNCHER_FIELD).get(RuntimeConfigKeys.ZGC);
            }
            String value = saved(root, field, proton);
            String source = node == null ? "platform-default" : "global-config";
            final String overridden = jvmOverride(field);
            if (!valid) {
                value = field.nativeOptimization() ? "false" : field.defaultValue(proton);
                source = SOURCE_INVALID_CONFIG;
            } else if (overridden != null) {
                value = overridden;
                source = "jvm-override";
            } else if (field == Field.REDUCE_AUTO_BACKUP && System.getenv("TURBOISM_REDUCE_AUTO_BACKUP") != null) {
                String override = System.getenv("TURBOISM_REDUCE_AUTO_BACKUP").trim();
                if (!override.isEmpty()) {
                    value = Boolean.toString(java.util.Set.of("1", "true", "yes", "on")
                            .contains(override.toLowerCase(java.util.Locale.ROOT)));
                    source = "environment-override";
                }
            }
            values.put(field, new Value(value, source));
        }
        return new PerformanceSettingsConfig(values);
    }

    /**
     * Reads an editable preference using the same field defaults as startup, without diagnostic overrides.
     *
     * @param root the root
     * @param field the field
     * @param proton whether proton is enabled
     * @return the saved
     */
    public static String saved(JsonNode root, Field field, boolean proton) {
        JsonNode node = (field.launcher ? root.path(LAUNCHER_FIELD) : root).get(field.key);
        if (field.nativeOptimization()
                && root instanceof ObjectNode rootObject
                && needsLegacyDefaultsMigration(rootObject)) {
            if (isExplicitOffPreset(rootObject)) {
                return node == null || node.isNull() ? Boolean.FALSE.toString() : node.asText();
            }
            if (shouldPromoteOnRead(optimizationDefaultsVersion(rootObject), field) && isExplicitFalse(node)) {
                return Boolean.TRUE.toString();
            }
        }
        if (field == Field.GC && (node == null || node.isNull())) {
            final JsonNode legacyZgc = root.path(LAUNCHER_FIELD).get(RuntimeConfigKeys.ZGC);
            if (legacyZgc != null && legacyZgc.isBoolean() && legacyZgc.booleanValue()) {
                return dev.turboism.internal.core.CubismJvmSettingsService.GcMode.ZGC.configValue();
            }
        }
        return node == null || node.isNull() ? field.defaultValue(proton) : node.asText();
    }

    /**
     * Migrates unversioned, v1, or v2 optimization defaults once toward the current epoch while
     * preserving an explicit {@code OFF} preset, and stamps {@link #OPTIMIZATION_DEFAULTS_VERSION_FIELD}.
     *
     * @param root configuration document to migrate in place
     * @return {@code true} when the document changed
     */
    public static boolean migrateLegacyDefaults(final ObjectNode root) {
        if (!needsLegacyDefaultsMigration(root)) {
            return false;
        }
        final int version = optimizationDefaultsVersion(root);
        if (isExplicitOffPreset(root)) {
            fillMissingOptimizationsAsFalse(root);
        } else if (version == V1_OPTIMIZATION_DEFAULTS_VERSION) {
            promoteLauncherFieldIfFalse(root, OptimizationCatalog.MESA_GL_THREAD.key());
            promoteLauncherFieldIfFalse(root, OptimizationCatalog.INCREMENTAL_UPDATE.key());
            promoteLauncherFieldIfFalse(root, OptimizationCatalog.INCREMENTAL_UPDATE_AFFECTERS.key());
        } else if (version == V2_OPTIMIZATION_DEFAULTS_VERSION) {
            promoteLauncherFieldIfFalse(root, OptimizationCatalog.INCREMENTAL_UPDATE.key());
            promoteLauncherFieldIfFalse(root, OptimizationCatalog.INCREMENTAL_UPDATE_AFFECTERS.key());
        } else {
            for (final Optimization optimization : OptimizationCatalog.legacyPromotedDefaults()) {
                promoteLauncherFieldIfFalse(root, optimization.key());
            }
        }
        root.put(OPTIMIZATION_DEFAULTS_VERSION_FIELD, CURRENT_OPTIMIZATION_DEFAULTS_VERSION);
        return true;
    }

    private static boolean shouldPromoteOnRead(final int version, final Field field) {
        if (version == V1_OPTIMIZATION_DEFAULTS_VERSION) {
            return field == Field.MESA_GL_THREAD
                    || field == Field.INCREMENTAL_UPDATE
                    || field == Field.INCREMENTAL_UPDATE_AFFECTERS;
        }
        if (version == V2_OPTIMIZATION_DEFAULTS_VERSION) {
            return field == Field.INCREMENTAL_UPDATE || field == Field.INCREMENTAL_UPDATE_AFFECTERS;
        }
        return OptimizationCatalog.isLegacyPromotedDefaultKey(field.key);
    }

    private static void fillMissingOptimizationsAsFalse(final ObjectNode root) {
        for (final Optimization optimization : OptimizationCatalog.persisted()) {
            final ObjectNode parent = optimization.access() == Optimization.Access.PERSISTED_LAUNCHER
                    ? root.withObject(LAUNCHER_FIELD)
                    : root;
            final JsonNode existing = parent.get(optimization.key());
            if (existing == null || existing.isNull()) {
                parent.put(optimization.key(), false);
            }
        }
    }

    private static void promoteLauncherFieldIfFalse(final ObjectNode root, final String key) {
        final JsonNode launcher = root.get(LAUNCHER_FIELD);
        if (launcher instanceof ObjectNode launcherObject && isExplicitFalse(launcherObject.get(key))) {
            launcherObject.put(key, true);
        }
    }

    private static ObjectNode persistLegacyDefaultsMigration(
            final RuntimeConfigRepository repository, final ObjectNode readRoot) {
        try {
            return repository.update(current -> {
                migrateLegacyDefaults(current);
                return current;
            });
        } catch (RuntimeException failure) {
            final ObjectNode fallback = readRoot.deepCopy();
            migrateLegacyDefaults(fallback);
            return fallback;
        }
    }

    private static boolean needsLegacyDefaultsMigration(final ObjectNode root) {
        if (root == null) {
            return false;
        }
        final int version = optimizationDefaultsVersion(root);
        if (version >= CURRENT_OPTIMIZATION_DEFAULTS_VERSION) {
            return false;
        }
        if (version >= V1_OPTIMIZATION_DEFAULTS_VERSION) {
            return true;
        }
        return isExplicitOffPreset(root) || hasEnabledPersistedOptimization(root);
    }

    private static int optimizationDefaultsVersion(final JsonNode root) {
        if (root == null || !root.has(OPTIMIZATION_DEFAULTS_VERSION_FIELD)) {
            return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION;
        }
        final JsonNode versionNode = root.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD);
        if (versionNode == null || versionNode.isNull() || !versionNode.isIntegralNumber()) {
            return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION;
        }
        final long version = versionNode.longValue();
        if (version < V1_OPTIMIZATION_DEFAULTS_VERSION) {
            return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION;
        }
        return (int) Math.min(version, Integer.MAX_VALUE);
    }

    private static boolean isExplicitOffPreset(final JsonNode root) {
        final JsonNode modelUpdateSkip = readOptimizationNode(root, OptimizationCatalog.MODEL_UPDATE_SKIP);
        final JsonNode atlasLoading = readOptimizationNode(root, OptimizationCatalog.ATLAS_LOADING);
        return isExplicitFalse(modelUpdateSkip)
                && isExplicitFalse(atlasLoading)
                && !hasEnabledPersistedOptimization(root);
    }

    private static boolean hasEnabledPersistedOptimization(final JsonNode root) {
        for (final Optimization optimization : OptimizationCatalog.persisted()) {
            final JsonNode node = readOptimizationNode(root, optimization);
            if (node != null && node.isBoolean() && node.booleanValue()) {
                return true;
            }
        }
        return false;
    }

    private static JsonNode readOptimizationNode(final JsonNode root, final Optimization optimization) {
        final JsonNode container =
                optimization.access() == Optimization.Access.PERSISTED_LAUNCHER ? root.get(LAUNCHER_FIELD) : root;
        return container instanceof ObjectNode object ? object.get(optimization.key()) : null;
    }

    private static boolean isExplicitFalse(final JsonNode node) {
        return node != null && node.isBoolean() && !node.booleanValue();
    }

    /**
     * The {@code -D} override in force for one field, or {@code null} when none is set.
     *
     * <p>The names come from the catalogue row that owns the field and are tried in declaration
     * order, so {@code turboism.optimization.<key>} still wins over the legacy aliases earlier
     * launchers documented. The five fields without a catalogue row - the JVM selection, the
     * managed-runtime path, the ZGC switch, the memory profile and the auto-backup switch - are not
     * native optimizations and have no override.</p>
     */
    private static String jvmOverride(final Field field) {
        final Optimization optimization = OptimizationCatalog.byKey(field.key).orElse(null);
        if (optimization == null) return null;
        for (final String property : optimization.overrideProperties()) {
            final String overridden = System.getProperty(property);
            if (overridden != null) return Boolean.toString(Boolean.parseBoolean(overridden));
        }
        return null;
    }

    /**
     * Reads a persisted boolean performance preference from {@code repository}, returning
     * {@code false} if the configuration file cannot be read or parsed.
     *
     * <p>The preference service in this package persists a single boolean through the same
     * repository; sharing the read keeps its unreadable-file policy identical to the startup
     * snapshot instead of restating the same try/catch.
     *
     * @param repository the configuration repository to read from
     * @param field the boolean performance setting field
     * @return {@code true} only when the persisted or default value parses as {@code true}
     */
    public static boolean readSavedBoolean(RuntimeConfigRepository repository, Field field) {
        try {
            return Boolean.parseBoolean(saved(repository.read(), field, ProtonEnvironment.underWineOrProton()));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /**
     * Explicitly persists a selection through the validated atomic global repository.
     *
     * @param repository the repository
     * @param field the field
     * @param value the value
     */
    public static void save(RuntimeConfigRepository repository, Field field, String value) {
        repository.update(root -> {
            migrateLegacyDefaults(root);
            var parent = field.launcher ? root.withObject(LAUNCHER_FIELD) : root;
            if (field == Field.GRAAL_VM_PATH && value.isEmpty()) {
                parent.remove(field.key);
            } else if (field.booleanValue()) {
                if (!"true".equals(value) && !"false".equals(value))
                    throw new IllegalArgumentException("Expected boolean");
                parent.put(field.key, Boolean.parseBoolean(value));
            } else {
                parent.put(field.key, value);
                if (field == Field.GC) {
                    parent.remove(RuntimeConfigKeys.ZGC);
                }
            }
            if (field.nativeOptimization() || field == Field.GC) {
                root.put(OPTIMIZATION_DEFAULTS_VERSION_FIELD, CURRENT_OPTIMIZATION_DEFAULTS_VERSION);
            }
            return root;
        });
    }

    /**
     * Immutable startup choice for a field.
     *
     * @param field the field
     * @return the value
     */
    public Value value(Field field) {
        return values.get(field);
    }
}
