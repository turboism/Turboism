package dev.turboism.plugin.uitheme.service;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.ui.UserFileErrorCode;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Maps internal archive issue codes, storage/user-file error codes, and fallback outcomes into
 * localized plain-language strings while logging the raw diagnostic identifier.
 */
final class ThemeDiagnosticFormatter {

    private static final String UNKNOWN_KEY = "theme.diagnostic.unknown";

    private static final Map<String, String> CODE_TO_KEY = Map.ofEntries(
            // Archive issue codes (ThemePackageArchive)
            Map.entry("ARCHIVE_TOO_LARGE", "theme.diagnostic.archiveTooLarge"),
            Map.entry("ARCHIVE_ENTRY_LIMIT", "theme.diagnostic.archiveEntryLimit"),
            Map.entry("ARCHIVE_ENTRY_TOO_LARGE", "theme.diagnostic.archiveEntryTooLarge"),
            Map.entry("ARCHIVE_INVALID", "theme.diagnostic.archiveInvalid"),
            Map.entry("PACKAGE_INVALID", "theme.diagnostic.packageInvalid"),
            // StorageErrorCode & UserFileErrorCode
            Map.entry(StorageErrorCode.INVALID_PATH.name(), "theme.diagnostic.invalidPath"),
            Map.entry(StorageErrorCode.PERMISSION_DENIED.name(), "theme.diagnostic.permissionDenied"),
            Map.entry(StorageErrorCode.NOT_FOUND.name(), "theme.diagnostic.notFound"),
            Map.entry(StorageErrorCode.ALREADY_EXISTS.name(), "theme.diagnostic.alreadyExists"),
            Map.entry(StorageErrorCode.TYPE_MISMATCH.name(), "theme.diagnostic.typeMismatch"),
            Map.entry(StorageErrorCode.SIZE_LIMIT_EXCEEDED.name(), "theme.diagnostic.sizeLimitExceeded"),
            Map.entry(StorageErrorCode.QUOTA_EXCEEDED.name(), "theme.diagnostic.quotaExceeded"),
            Map.entry(StorageErrorCode.LINK_ESCAPE.name(), "theme.diagnostic.linkEscape"),
            Map.entry(StorageErrorCode.ATOMIC_REPLACE_UNAVAILABLE.name(), "theme.diagnostic.atomicReplaceUnavailable"),
            Map.entry(
                    StorageErrorCode.CROSS_ROOT_ATOMIC_MOVE_UNSUPPORTED.name(),
                    "theme.diagnostic.crossRootAtomicMoveUnsupported"),
            Map.entry(StorageErrorCode.PARTIAL_DELETE.name(), "theme.diagnostic.partialDelete"),
            Map.entry(StorageErrorCode.CONFLICT.name(), "theme.diagnostic.conflict"),
            Map.entry(StorageErrorCode.CANCELED.name(), "theme.diagnostic.canceled"),
            Map.entry(StorageErrorCode.RUNTIME_UNAVAILABLE.name(), "theme.diagnostic.runtimeUnavailable"),
            Map.entry(StorageErrorCode.IO_FAILURE.name(), "theme.diagnostic.ioFailure"),
            Map.entry(UserFileErrorCode.INVALID_GRANT.name(), "theme.diagnostic.invalidGrant"),
            Map.entry(UserFileErrorCode.MODE_MISMATCH.name(), "theme.diagnostic.modeMismatch"),
            Map.entry(UserFileErrorCode.GRANT_EXPIRED.name(), "theme.diagnostic.grantExpired"),
            Map.entry(UserFileErrorCode.GRANT_REVOKED.name(), "theme.diagnostic.grantRevoked"),
            Map.entry(UserFileErrorCode.FOREIGN_GRANT.name(), "theme.diagnostic.foreignGrant"),
            // Fallback outcome names
            Map.entry("UNAVAILABLE", "theme.diagnostic.unavailable"),
            Map.entry("INVALID", "theme.diagnostic.invalid"),
            Map.entry("FAILED", "theme.diagnostic.failed"),
            Map.entry("APPLY_FAILED", "theme.diagnostic.applyFailed"),
            Map.entry("RESTORE_FAILED", "theme.diagnostic.restoreFailed"));

    private final PluginLocalization localization;
    private final PluginLogger logger;

    ThemeDiagnosticFormatter(final PluginLocalization localization, final PluginLogger logger) {
        this.localization = Objects.requireNonNull(localization, "localization");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Logs the raw diagnostic code and returns a localized plain-language reason suitable for
     * inline banners and status notifications.
     */
    String format(final String operation, final Optional<String> diagnosticId, final String fallbackCode) {
        final String rawDiagnostic = diagnosticId == null
                ? null
                : diagnosticId
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .orElse(null);
        final String rawFallback = fallbackCode == null || fallbackCode.isBlank() ? null : fallbackCode.trim();

        final String loggedCode =
                rawDiagnostic != null ? rawDiagnostic : (rawFallback != null ? rawFallback : "UNKNOWN");
        if (rawDiagnostic != null && rawFallback != null && !rawDiagnostic.equals(rawFallback)) {
            logger.warn(
                    "Theme manager " + operation + " diagnostic: " + rawDiagnostic + " (outcome=" + rawFallback + ")");
        } else {
            logger.warn("Theme manager " + operation + " diagnostic: " + loggedCode);
        }

        final String key =
                resolveKey(rawDiagnostic).or(() -> resolveKey(rawFallback)).orElse(UNKNOWN_KEY);
        return localization.text(key);
    }

    private static Optional<String> resolveKey(final String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(CODE_TO_KEY.get(code.toUpperCase(Locale.ROOT)));
    }
}
