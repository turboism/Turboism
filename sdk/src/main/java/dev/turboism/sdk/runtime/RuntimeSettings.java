package dev.turboism.sdk.runtime;

import java.util.Objects;
import java.util.Set;

/**
 * Immutable global runtime settings edited by Turboism's built-in settings panel.
 *
 * @param safeMode the safe mode
 * @param logLevel the log level
 * @param maxLogStorageMiB the max log storage mi b
 * @param skipStartupUpdateCheck the skip startup update check
 * @param skipStartupSplash the skip startup splash
 * @param skipStartupInformation the skip startup information
 * @param separateExportSaveDirectory the separate export save directory
 * @param locale the locale
 * @param useTextIcon the use text icon
 * @param writeConfigToProjectFile whether Turboism writes plugin configuration entries into project archives
 * @param useStandaloneFormat whether Turboism uses standalone .tcmo3/.tcan3/.tmoc3 formats on save/export
 */
public record RuntimeSettings(
        boolean safeMode,
        String logLevel,
        int maxLogStorageMiB,
        boolean skipStartupUpdateCheck,
        boolean skipStartupSplash,
        boolean skipStartupInformation,
        boolean separateExportSaveDirectory,
        String locale,
        boolean useTextIcon,
        boolean writeConfigToProjectFile,
        boolean useStandaloneFormat) {
    /** Constant for default max log storage mib. */
    public static final int DEFAULT_MAX_LOG_STORAGE_MIB = 100;
    /** Constant for min max log storage mib. */
    public static final int MIN_MAX_LOG_STORAGE_MIB = 1;
    /** Constant for max max log storage mib. */
    public static final int MAX_MAX_LOG_STORAGE_MIB = 4_096;
    /** Constant for default locale. */
    public static final String DEFAULT_LOCALE = "system";
    /** Default value for writing Turboism configuration into project files. */
    public static final boolean DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE = false;
    /** Default value for using standalone formats (.tcmo3 / .tcan3 / .tmoc3). */
    public static final boolean DEFAULT_USE_STANDALONE_FORMAT = false;
    /** Constant for locale options. */
    public static final java.util.List<String> LOCALE_OPTIONS =
            java.util.List.of("system", "en", "ja", "ko", "zh-Hans", "zh-Hant");

    private static final Set<String> LOG_LEVEL_OPTIONS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL");

    /**
     * Source- and binary-compatible constructor retaining the 9-component canonical signature.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     * @param locale the locale
     * @param useTextIcon the use text icon
     */
    public RuntimeSettings(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale,
            final boolean useTextIcon) {
        this(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon,
                DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE,
                DEFAULT_USE_STANDALONE_FORMAT);
    }

    /**
     * Creates a new {@code RuntimeSettings} instance.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     */
    public RuntimeSettings(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory) {
        this(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                DEFAULT_LOCALE,
                false);
    }

    /**
     * Source-compatible constructor retaining the pre-useTextIcon canonical signature.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     * @param locale the locale
     */
    public RuntimeSettings(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale) {
        this(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                false);
    }

    /**
     * Creates a new {@code RuntimeSettings} instance.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     */
    public RuntimeSettings(
            final boolean safeMode,
            final String logLevel,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation) {
        this(
                safeMode,
                logLevel,
                DEFAULT_MAX_LOG_STORAGE_MIB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                false,
                DEFAULT_LOCALE,
                false);
    }

    /**
     * Creates a new {@code RuntimeSettings} instance.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     * @param locale the locale
     * @param useTextIcon the use text icon
     * @param writeConfigToProjectFile whether plugin archive configs are written into saved project files
     * @param useStandaloneFormat whether standalone .tcmo3/.tcan3/.tmoc3 formats are enabled
     */
    public RuntimeSettings {
        logLevel = Objects.requireNonNull(logLevel, "logLevel");
        locale = Objects.requireNonNull(locale, "locale");
        if (!LOG_LEVEL_OPTIONS.contains(logLevel)) {
            throw new IllegalArgumentException("unsupported logLevel: " + logLevel);
        }
        if (!LOCALE_OPTIONS.contains(locale)) {
            throw new IllegalArgumentException("unsupported locale: " + locale);
        }
        if (maxLogStorageMiB < MIN_MAX_LOG_STORAGE_MIB || maxLogStorageMiB > MAX_MAX_LOG_STORAGE_MIB) {
            throw new IllegalArgumentException("unsupported maxLogStorageMiB: " + maxLogStorageMiB);
        }
    }
}
