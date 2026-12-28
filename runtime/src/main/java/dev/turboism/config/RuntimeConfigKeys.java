package dev.turboism.config;

/**
 * Canonical JSON field names of the {@code turboism.runtime.config} document.
 *
 * <p>The validator, the repository, and every reader of {@code config.json} share these names.
 * One shared spelling prevents a field from being validated under one name and persisted under
 * another.</p>
 */
public final class RuntimeConfigKeys {

    /** Value of the {@code format} field that identifies the runtime config document. */
    public static final String FORMAT = "turboism.runtime.config";

    public static final String FORMAT_FIELD = "format";
    public static final String SCHEMA_VERSION_FIELD = "schemaVersion";

    /** Root field marking the legacy optimization defaults migration epoch. */
    public static final String OPTIMIZATION_DEFAULTS_VERSION_FIELD = "optimizationDefaultsVersion";

    // Root fields.
    public static final String WORKTREE_ID = "worktreeId";
    public static final String PLUGIN_DIRS = "pluginDirs";
    public static final String DISABLED_PLUGINS = "disabledPlugins";
    public static final String LOG_LEVEL = "logLevel";
    public static final String MAX_LOG_STORAGE_MIB = "maxLogStorageMiB";
    public static final String LOCALE = "locale";
    public static final String USE_TEXT_ICON = "useTextIcon";
    /** Root boolean enabling plugin configuration persistence inside document archives. */
    public static final String WRITE_CONFIG_TO_PROJECT_FILE = "writeConfigToProjectFile";

    /** Root boolean enabling Turboism standalone document formats ({@code .tcmo3}/{@code .tcan3}/{@code .tmoc3}). */
    public static final String USE_STANDALONE_FORMAT = "useStandaloneFormat";

    public static final String SAFE_MODE = "safeMode";
    public static final String DIAGNOSTICS = "diagnostics";
    public static final String HOOKS = "hooks";
    public static final String GUIDE = RuntimeGuidePreferences.GUIDE_FIELD;
    public static final String LAUNCHER = "launcher";
    public static final String TEXTURE_ATLAS = "textureAtlas";
    public static final String REDUCE_AUTO_BACKUP = "reduceAutoBackup";

    // hooks children.
    public static final String DISABLED_IDS = "disabledIds";
    public static final String DENYLISTED_CLASSES = "denylistedClasses";
    public static final String STARTUP = "startup";

    // hooks.startup children.
    public static final String SKIP_UPDATE_CHECK = "skipUpdateCheck";
    public static final String SKIP_SPLASH = "skipSplash";
    public static final String SKIP_INFORMATION = "skipInformation";
    public static final String SEPARATE_EXPORT_SAVE_DIRECTORY = "separateExportSaveDirectory";

    // guide children.
    public static final String SHOW_ON_STARTUP = RuntimeGuidePreferences.SHOW_ON_STARTUP_FIELD;

    // launcher children.
    public static final String CUBISM_JVM = "cubismJvm";
    public static final String GRAAL_VM_PATH = "graalVmPath";
    public static final String GC = "gc";
    public static final String ZGC = "zgc";
    public static final String MEMORY_PROFILE = "memoryProfile";

    // textureAtlas children.
    public static final String ALGORITHM_ID = "algorithmId";
    public static final String PARALLEL = "parallel";

    // Dotted diagnostic paths of nested fields.
    public static final String PLUGIN_DIRS_ELEMENT_PATH = PLUGIN_DIRS + "[]";
    public static final String HOOKS_DISABLED_IDS_PATH = HOOKS + "." + DISABLED_IDS;
    public static final String HOOKS_DENYLISTED_CLASSES_PATH = HOOKS + "." + DENYLISTED_CLASSES;
    public static final String HOOKS_STARTUP_PATH = HOOKS + "." + STARTUP;
    public static final String GUIDE_SHOW_ON_STARTUP_PATH = GUIDE + "." + SHOW_ON_STARTUP;
    public static final String LAUNCHER_CUBISM_JVM_PATH = LAUNCHER + "." + CUBISM_JVM;
    public static final String LAUNCHER_GRAAL_VM_PATH = LAUNCHER + "." + GRAAL_VM_PATH;
    public static final String LAUNCHER_GC_PATH = LAUNCHER + "." + GC;
    public static final String LAUNCHER_ZGC_PATH = LAUNCHER + "." + ZGC;
    public static final String LAUNCHER_MEMORY_PROFILE_PATH = LAUNCHER + "." + MEMORY_PROFILE;
    public static final String TEXTURE_ATLAS_ALGORITHM_ID_PATH = TEXTURE_ATLAS + "." + ALGORITHM_ID;
    public static final String TEXTURE_ATLAS_PARALLEL_PATH = TEXTURE_ATLAS + "." + PARALLEL;

    private RuntimeConfigKeys() {}
}
