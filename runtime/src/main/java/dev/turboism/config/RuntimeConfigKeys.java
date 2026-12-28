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

    /** Format field. */
    public static final String FORMAT_FIELD = "format";
    /** Schema version field. */
    public static final String SCHEMA_VERSION_FIELD = "schemaVersion";

    /** Root field marking the legacy optimization defaults migration epoch. */
    public static final String OPTIMIZATION_DEFAULTS_VERSION_FIELD = "optimizationDefaultsVersion";

    // Root fields.
    /** Worktree id. */
    public static final String WORKTREE_ID = "worktreeId";
    /** Plugin dirs. */
    public static final String PLUGIN_DIRS = "pluginDirs";
    /** Disabled plugins. */
    public static final String DISABLED_PLUGINS = "disabledPlugins";
    /** Log level. */
    public static final String LOG_LEVEL = "logLevel";
    /** Max log storage mib. */
    public static final String MAX_LOG_STORAGE_MIB = "maxLogStorageMiB";
    /** Locale. */
    public static final String LOCALE = "locale";
    /** Use text icon. */
    public static final String USE_TEXT_ICON = "useTextIcon";
    /** Root boolean enabling plugin configuration persistence inside document archives. */
    public static final String WRITE_CONFIG_TO_PROJECT_FILE = "writeConfigToProjectFile";

    /** Root boolean enabling Turboism standalone document formats ({@code .tcmo3}/{@code .tcan3}/{@code .tmoc3}). */
    public static final String USE_STANDALONE_FORMAT = "useStandaloneFormat";

    /** Safe mode. */
    public static final String SAFE_MODE = "safeMode";
    /** Diagnostics. */
    public static final String DIAGNOSTICS = "diagnostics";
    /** Hooks. */
    public static final String HOOKS = "hooks";
    /** Guide. */
    public static final String GUIDE = RuntimeGuidePreferences.GUIDE_FIELD;
    /** Launcher. */
    public static final String LAUNCHER = "launcher";
    /** Texture atlas. */
    public static final String TEXTURE_ATLAS = "textureAtlas";
    /** Reduce auto backup. */
    public static final String REDUCE_AUTO_BACKUP = "reduceAutoBackup";

    // hooks children.
    /** Disabled ids. */
    public static final String DISABLED_IDS = "disabledIds";
    /** Denylisted classes. */
    public static final String DENYLISTED_CLASSES = "denylistedClasses";
    /** Startup. */
    public static final String STARTUP = "startup";

    // hooks.startup children.
    /** Skip update check. */
    public static final String SKIP_UPDATE_CHECK = "skipUpdateCheck";
    /** Skip splash. */
    public static final String SKIP_SPLASH = "skipSplash";
    /** Skip information. */
    public static final String SKIP_INFORMATION = "skipInformation";
    /** Separate export save directory. */
    public static final String SEPARATE_EXPORT_SAVE_DIRECTORY = "separateExportSaveDirectory";

    // guide children.
    /** Show on startup. */
    public static final String SHOW_ON_STARTUP = RuntimeGuidePreferences.SHOW_ON_STARTUP_FIELD;

    // launcher children.
    /** Cubism jvm. */
    public static final String CUBISM_JVM = "cubismJvm";
    /** Graal vm path. */
    public static final String GRAAL_VM_PATH = "graalVmPath";
    /** Gc. */
    public static final String GC = "gc";
    /** Zgc. */
    public static final String ZGC = "zgc";
    /** Memory profile. */
    public static final String MEMORY_PROFILE = "memoryProfile";

    // textureAtlas children.
    /** Algorithm id. */
    public static final String ALGORITHM_ID = "algorithmId";
    /** Parallel. */
    public static final String PARALLEL = "parallel";

    // Dotted diagnostic paths of nested fields.
    /** Plugin dirs element path. */
    public static final String PLUGIN_DIRS_ELEMENT_PATH = PLUGIN_DIRS + "[]";
    /** Hooks disabled ids path. */
    public static final String HOOKS_DISABLED_IDS_PATH = HOOKS + "." + DISABLED_IDS;
    /** Hooks denylisted classes path. */
    public static final String HOOKS_DENYLISTED_CLASSES_PATH = HOOKS + "." + DENYLISTED_CLASSES;
    /** Hooks startup path. */
    public static final String HOOKS_STARTUP_PATH = HOOKS + "." + STARTUP;
    /** Guide show on startup path. */
    public static final String GUIDE_SHOW_ON_STARTUP_PATH = GUIDE + "." + SHOW_ON_STARTUP;
    /** Launcher cubism jvm path. */
    public static final String LAUNCHER_CUBISM_JVM_PATH = LAUNCHER + "." + CUBISM_JVM;
    /** Launcher graal vm path. */
    public static final String LAUNCHER_GRAAL_VM_PATH = LAUNCHER + "." + GRAAL_VM_PATH;
    /** Launcher gc path. */
    public static final String LAUNCHER_GC_PATH = LAUNCHER + "." + GC;
    /** Launcher zgc path. */
    public static final String LAUNCHER_ZGC_PATH = LAUNCHER + "." + ZGC;
    /** Launcher memory profile path. */
    public static final String LAUNCHER_MEMORY_PROFILE_PATH = LAUNCHER + "." + MEMORY_PROFILE;
    /** Texture atlas algorithm id path. */
    public static final String TEXTURE_ATLAS_ALGORITHM_ID_PATH = TEXTURE_ATLAS + "." + ALGORITHM_ID;
    /** Texture atlas parallel path. */
    public static final String TEXTURE_ATLAS_PARALLEL_PATH = TEXTURE_ATLAS + "." + PARALLEL;

    private RuntimeConfigKeys() {}
}
