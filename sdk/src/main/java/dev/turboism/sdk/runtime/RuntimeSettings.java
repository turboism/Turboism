package dev.turboism.sdk.runtime;

import java.util.Objects;
import java.util.Set;

/** Immutable global runtime settings edited by Turboism's built-in settings panel. */
public record RuntimeSettings(
        boolean safeMode,
        String logLevel,
        int maxLogStorageMiB,
        boolean skipStartupUpdateCheck,
        boolean skipStartupSplash,
        boolean skipStartupInformation,
        boolean separateExportSaveDirectory,
        String locale,
        boolean useTextIcon) {
    public static final int DEFAULT_MAX_LOG_STORAGE_MIB = 100;
    public static final int MIN_MAX_LOG_STORAGE_MIB = 1;
    public static final int MAX_MAX_LOG_STORAGE_MIB = 4_096;
    public static final String DEFAULT_LOCALE = "system";
    public static final java.util.List<String> LOCALE_OPTIONS =
            java.util.List.of("system", "en", "ja", "ko", "zh-Hans", "zh-Hant");
    private static final Set<String> LOG_LEVEL_OPTIONS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL");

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

    /** Source-compatible constructor retaining the pre-useTextIcon canonical signature. */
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
