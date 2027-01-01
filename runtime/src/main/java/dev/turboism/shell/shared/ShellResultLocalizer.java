package dev.turboism.shell.shared;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.CompatibilityStatus;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.ExplanationReason;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility.CompatibilityDetail;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.Objects;
import java.util.Optional;

/**
 * Unified desktop shell localizer that translates structured backend operation codes, compatibility
 * verdicts, and coordinated update explanations into localized user-facing text without exposing
 * raw English diagnostic messages or internal error code prefixes.
 */
public final class ShellResultLocalizer {

    /** Shell UI constant {@code CODE_INSTALL_CANCELLED}. */
    public static final String CODE_INSTALL_CANCELLED = "PLUGIN_INSTALL_CANCELLED";
    /** Shell UI constant {@code CODE_DOWNLOAD_CANCELLED}. */
    public static final String CODE_DOWNLOAD_CANCELLED = "PLUGIN_DOWNLOAD_CANCELLED";

    private ShellResultLocalizer() {}
    /**
     * Returns {@code true} when an {@link OperationResult} represents a neutral user cancellation.
     *
     * @param result the result
     * @return the result
     */
    public static boolean isCancellation(final OperationResult result) {
        if (result == null) {
            return false;
        }
        final String code = result.code();
        return CODE_INSTALL_CANCELLED.equals(code) || CODE_DOWNLOAD_CANCELLED.equals(code);
    }
    /**
     * Formats a localized neutral cancellation message for a cancelled {@link OperationResult}.
     *
     * @param i18n the i18n
     * @param result the result
     * @return the result
     */
    public static String formatCancellation(final PluginLocalization i18n, final OperationResult result) {
        Objects.requireNonNull(i18n, "i18n");
        if (result != null && CODE_DOWNLOAD_CANCELLED.equals(result.code())) {
            return i18n.text("market.status.cancelled");
        }
        return i18n.text("plugins.result.install-cancelled");
    }
    /**
     * Formats a localized message for an accepted {@link OperationResult} using its structured code.
     *
     * @param i18n the i18n
     * @param result the result
     * @return the result
     */
    public static String formatAccepted(final PluginLocalization i18n, final OperationResult result) {
        Objects.requireNonNull(i18n, "i18n");
        if (result == null) {
            return i18n.text("market.restart-required");
        }
        return switch (result.code()) {
            case "PLUGIN_HOT_APPLIED" -> i18n.text("plugins.result.hot-applied");
            case "PLUGIN_INSTALL_PENDING", "PLUGIN_INSTALL_STAGED", "PLUGIN_INSTALLED" ->
                i18n.text("plugins.result.install-pending");
            case "PLUGIN_UNINSTALL_PENDING", "PLUGIN_UNINSTALL_STAGED" -> i18n.text("plugins.result.uninstall-pending");
            case "PLUGIN_ENABLE_PENDING" -> i18n.text("plugins.result.enable-pending");
            case "PLUGIN_DISABLE_PENDING" -> i18n.text("plugins.result.disable-pending");
            case "PLUGIN_DISABLE_ALL_NONE" -> i18n.text("plugins.result.disable-all-none");
            case "PLUGIN_DISABLE_ALL_APPLIED" -> i18n.text("plugins.result.disable-all-applied");
            case "PLUGIN_DISABLE_ALL_PENDING" -> i18n.text("plugins.result.disable-all-pending");
            case "PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED" ->
                i18n.text("plugins.result.restricted-mode-enabled-applied");
            case "PLUGIN_RESTRICTED_MODE_ENABLED_PARTIAL" ->
                i18n.text("plugins.result.restricted-mode-enabled-partial");
            case "PLUGIN_RESTRICTED_MODE_ENABLED_PENDING" ->
                i18n.text("plugins.result.restricted-mode-enabled-pending");
            case "PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED" ->
                i18n.text("plugins.result.restricted-mode-disabled-applied");
            case "PLUGIN_RESTRICTED_MODE_DISABLED_PARTIAL" ->
                i18n.text("plugins.result.restricted-mode-disabled-partial");
            case "PLUGIN_RESTRICTED_MODE_DISABLED_PENDING" ->
                i18n.text("plugins.result.restricted-mode-disabled-pending");
            case "PLUGIN_BATCH_ENABLE_APPLIED" -> i18n.text("plugins.result.batch-enable-applied");
            case "PLUGIN_BATCH_ENABLE_PENDING" -> i18n.text("plugins.result.batch-enable-pending");
            case "PLUGIN_BATCH_ENABLE_PARTIAL" -> i18n.text("plugins.result.batch-enable-partial");
            case "PLUGIN_BATCH_DISABLE_APPLIED" -> i18n.text("plugins.result.batch-disable-applied");
            case "PLUGIN_BATCH_DISABLE_PENDING" -> i18n.text("plugins.result.batch-disable-pending");
            case "PLUGIN_BATCH_DISABLE_PARTIAL" -> i18n.text("plugins.result.batch-disable-partial");
            case "PLUGIN_BATCH_UNINSTALL_APPLIED" -> i18n.text("plugins.result.batch-uninstall-applied");
            case "PLUGIN_BATCH_UNINSTALL_PENDING" -> i18n.text("plugins.result.batch-uninstall-pending");
            case "PLUGIN_BATCH_UNINSTALL_PARTIAL" -> i18n.text("plugins.result.batch-uninstall-partial");
            case "PLUGIN_PENDING_DISCARDED" -> i18n.text("plugins.result.pending-discarded");
            default -> i18n.text("market.restart-required");
        };
    }
    /**
     * Formats a localized failure reason for a rejected {@link OperationResult} without exposing raw English text.
     *
     * @param i18n the i18n
     * @param result the result
     * @return the result
     */
    public static String formatRejected(final PluginLocalization i18n, final OperationResult result) {
        Objects.requireNonNull(i18n, "i18n");
        if (result == null) {
            return i18n.text("updates.error.unknown");
        }
        final String code = result.code();
        if (isGenericDiagnosticCode(code)) {
            final Optional<String> known = UpdateFailureFormatter.formatKnownMessage(i18n, result.message());
            if (known.isPresent()) {
                return known.get();
            }
        }
        final Optional<String> mapped = formatStructuredCode(i18n, code);
        if (mapped.isPresent()) {
            return mapped.get();
        }
        return UpdateFailureFormatter.formatKnownMessage(i18n, result.message())
                .orElseGet(() -> i18n.text("updates.error.unknown"));
    }
    /**
     * Formats a known machine-readable backend error code into localized text, if recognized.
     *
     * @param i18n the i18n
     * @param code the code
     * @return the result
     */
    public static Optional<String> formatStructuredCode(final PluginLocalization i18n, final String code) {
        Objects.requireNonNull(i18n, "i18n");
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return switch (code) {
            case CODE_INSTALL_CANCELLED -> Optional.of(i18n.text("plugins.result.install-cancelled"));
            case CODE_DOWNLOAD_CANCELLED -> Optional.of(i18n.text("market.status.cancelled"));
            case "DOWNLOAD_CANCELLED" -> Optional.of(i18n.text("updates.error.download_cancelled"));
            case CoordinatedPluginUpdateService.CoordinatedUpdateException.CODE_PENDING_REVIEW_REQUIRED ->
                Optional.of(i18n.text("updates.error.pending_review"));
            case "CONFLICT_PENDING_PLUGIN" -> Optional.of(i18n.text("updates.error.pending_conflict"));
            case "PLUGIN_PENDING_RECOVERY_REQUIRED" ->
                Optional.of(i18n.text("plugins.result.pending-recovery-required"));
            case "PLUGIN_FRAMEWORK_RECOVERY_PENDING" ->
                Optional.of(i18n.text("plugins.result.framework-recovery-pending"));
            case "TURBOISM_API_INCOMPATIBLE", "PLUGIN_META_BAD_VERSION_RANGE" ->
                Optional.of(i18n.text("plugins.result.turboism-api-incompatible"));
            case "PLUGIN_HOT_UPDATE_ROLLED_BACK" -> Optional.of(i18n.text("plugins.result.hot-update-rolled-back"));
            case "PLUGIN_CORE_PROTECTED" -> Optional.of(i18n.text("plugins.result.core-protected"));
            case "PLUGIN_NOT_INSTALLED" -> Optional.of(i18n.text("plugins.result.not-installed"));
            case "PLUGIN_CONFIG_REJECTED" -> Optional.of(i18n.text("plugins.result.config-rejected"));
            case "PLUGIN_INSTALL_FAILED", "PLUGIN_STAGE_REJECTED", "PLUGIN_STAGE_FAILED" ->
                Optional.of(i18n.text("plugins.result.install-failed"));
            case "PLUGIN_DOWNGRADE_NOT_ALLOWED" -> Optional.of(i18n.text("plugins.result.downgrade-not-allowed"));
            case "PLUGIN_INCOMPATIBLE" -> Optional.of(i18n.text("plugins.result.incompatible"));
            case "PLUGIN_DOWNLOAD_RESPONSE_TIMEOUT",
                    "PLUGIN_DOWNLOAD_READ_TIMEOUT",
                    "PLUGIN_DOWNLOAD_DEADLINE_EXCEEDED" -> Optional.of(i18n.text("updates.error.timeout"));
            case "PLUGIN_MIRROR_UNAVAILABLE", "PLUGIN_DOWNLOAD_HTTP_FAILED" ->
                Optional.of(i18n.text("updates.error.server"));
            case "PLUGIN_DOWNLOAD_CONNECTION_FAILED", "PLUGIN_DOWNLOAD_READ_FAILED" ->
                Optional.of(i18n.text("updates.error.network"));
            case "PLUGIN_DOWNLOAD_FAILED", "PLUGIN_DOWNLOAD_IO_FAILED", "PLUGIN_DOWNLOAD_WRITE_FAILED" ->
                Optional.of(i18n.text("plugins.result.download-failed"));
            case "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                    "PLUGIN_ARTIFACT_HASH_MISMATCH",
                    "DESCRIPTOR_SHA256_MISMATCH",
                    "PLUGIN_ID_MISMATCH",
                    "PLUGIN_VERSION_MISMATCH" -> Optional.of(i18n.text("plugins.result.verification-failed"));
            case "PLUGIN_PENDING_CONFLICT" -> Optional.of(i18n.text("plugins.result.pending-conflict"));
            case "PLUGIN_PENDING_BUSY" -> Optional.of(i18n.text("plugins.result.pending-busy"));
            case "PLUGIN_PENDING_UNAVAILABLE", "PLUGIN_PENDING_WORKER_REQUIRED" ->
                Optional.of(i18n.text("plugins.result.pending-unavailable"));
            case "PLUGIN_PENDING_EMPTY" -> Optional.of(i18n.text("plugins.result.pending-empty"));
            case "PLUGIN_RETIRED_ID" -> Optional.of(i18n.text("plugins.result.retired-id"));
            case "PYTHON_PLUGIN_ZIP_INVALID", "PLUGIN_ZIP_EXTRACT_FAILED", "PLUGIN_ZIP_UNREADABLE" ->
                Optional.of(i18n.text("plugins.result.package-invalid"));
            case "PLUGIN_ZIP_TOO_LARGE" -> Optional.of(i18n.text("plugins.result.package-too-large"));
            case "PLUGIN_UNSUPPORTED_PACKAGE_FORMAT" ->
                Optional.of(i18n.text("plugins.result.unsupported-package-format"));
            case "PLUGIN_DEPENDENCY_MISSING" -> Optional.of(i18n.text("plugins.result.dependency-missing"));
            case "PLUGIN_DEPENDENCY_INCOMPATIBLE" -> Optional.of(i18n.text("plugins.result.dependency-incompatible"));
            case "PLUGIN_BATCH_PARTIAL_FAILED" -> Optional.of(i18n.text("plugins.result.batch-partial-failed"));
            case "PLUGIN_BATCH_EMPTY" -> Optional.of(i18n.text("plugins.result.batch-empty"));
            case "PLUGIN_BATCH_UNINSTALL_FAILED" -> Optional.of(i18n.text("plugins.result.batch-uninstall-failed"));
            case "PLUGIN_INSTALL_BUSY" -> Optional.of(i18n.text("plugins.result.pending-busy"));
            case PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE ->
                Optional.of(i18n.text("plugins.result.python-runtime-unavailable"));
            case PythonInterpreterPreflight.CODE_VERSION_UNAVAILABLE ->
                Optional.of(i18n.text("plugins.result.python-version-unavailable"));
            case PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE ->
                Optional.of(i18n.text("plugins.result.python-version-incompatible"));
            case "PLUGIN_OPERATION_FAILED", "PLUGIN_OPERATION_REJECTED" ->
                Optional.of(i18n.text("updates.error.unknown"));
            default -> Optional.empty();
        };
    }
    /**
     * Formats a {@link PluginMarketStatus} for table and detail-pane display without raw English reasons.
     *
     * @param i18n the i18n
     * @param status the status
     * @return the result
     */
    public static String formatMarketStatus(final PluginLocalization i18n, final PluginMarketStatus status) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(status, "status");
        return switch (status.type()) {
            case INSTALLED ->
                i18n.text("market.state.installed") + " ("
                        + status.installedVersion().orElse("") + ")";
            case UPDATE_AVAILABLE ->
                i18n.text("market.state.update-available") + " ("
                        + status.installedVersion().orElse("") + " -> "
                        + status.targetRelease().map(CatalogRelease::version).orElse("") + ")";
            case NOT_INSTALLED -> i18n.text("market.state.not-installed");
            case INCOMPATIBLE -> {
                final String detail = status.compatibilityDetail()
                        .map(d -> formatCompatibilityDetail(i18n, d))
                        .orElseGet(() -> status.targetRelease().isEmpty()
                                ? i18n.text("market.incompatible.no-releases")
                                : i18n.text("market.incompatible.generic"));
                yield i18n.text("market.state.incompatible") + " (" + detail + ")";
            }
            case LOAD_FAILED ->
                i18n.text("market.state.load-failed") + " (" + i18n.text("market.load-failed.detail") + ")";
        };
    }
    /**
     * Formats structured compatibility rejection metadata into a concise localized explanation.
     *
     * @param i18n the i18n
     * @param detail the detail
     * @return the result
     */
    public static String formatCompatibilityDetail(final PluginLocalization i18n, final CompatibilityDetail detail) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(detail, "detail");
        return switch (detail.rejection()) {
            case TURBOISM_API -> {
                if ("API_RANGE_INVALID".equals(detail.code())) {
                    yield i18n.text("market.incompatible.api-invalid");
                }
                if (detail.requiredValue().isPresent() && detail.actualValue().isPresent()) {
                    yield i18n.format(
                            "market.incompatible.api-range",
                            detail.requiredValue().orElseThrow(),
                            detail.actualValue().orElseThrow());
                }
                if (detail.requiredValue().isPresent()) {
                    yield i18n.format(
                            "market.incompatible.api-required",
                            detail.requiredValue().orElseThrow());
                }
                yield i18n.text("market.incompatible.generic");
            }
            case CHANNEL -> {
                if (detail.requiredValue().isPresent() && detail.actualValue().isPresent()) {
                    yield i18n.format(
                            "market.incompatible.channel",
                            detail.requiredValue().orElseThrow(),
                            detail.actualValue().orElseThrow());
                }
                yield i18n.text("market.incompatible.generic");
            }
            case PLATFORM ->
                detail.requiredValue().isPresent()
                        ? i18n.format(
                                "market.incompatible.platform",
                                detail.requiredValue().orElseThrow())
                        : i18n.text("market.incompatible.generic");
            case CUBISM_HOST -> i18n.text("market.incompatible.cubism-host");
            case CUBISM_VERSION ->
                detail.actualValue().isPresent()
                        ? i18n.format(
                                "market.incompatible.cubism-version",
                                detail.actualValue().orElseThrow())
                        : i18n.text("market.incompatible.generic");
            case DEPENDENCY -> {
                final String depId = detail.dependencyId().orElse("");
                final String reqVer = detail.requiredValue().orElse("");
                if ("DEPENDENCY_CYCLE".equals(detail.code()) && !depId.isBlank()) {
                    yield i18n.format("market.incompatible.dependency-cycle", depId);
                }
                if ("DEPENDENCY_INVALID_RANGE".equals(detail.code()) && !depId.isBlank()) {
                    yield i18n.format("market.incompatible.dependency-invalid", depId);
                }
                if ("DEPENDENCY_VERSION_MISMATCH".equals(detail.code())
                        && !depId.isBlank()
                        && detail.actualValue().isPresent()) {
                    yield i18n.format(
                            "market.incompatible.dependency-version",
                            depId,
                            reqVer,
                            detail.actualValue().orElseThrow());
                }
                if (!depId.isBlank()) {
                    yield i18n.format("market.incompatible.dependency-missing", depId, reqVer);
                }
                yield i18n.text("market.incompatible.generic");
            }
            case PYTHON_VERSION -> {
                final String spec = detail.requiredValue().orElse("");
                yield switch (detail.code()) {
                    case PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE ->
                        spec.isBlank()
                                ? i18n.text("market.incompatible.python-generic")
                                : i18n.format("market.incompatible.python-runtime", spec);
                    case PythonInterpreterPreflight.CODE_VERSION_UNAVAILABLE ->
                        spec.isBlank()
                                ? i18n.text("market.incompatible.python-generic")
                                : i18n.format("market.incompatible.python-version-unknown", spec);
                    case PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE ->
                        (!spec.isBlank() && detail.actualValue().isPresent())
                                ? i18n.format(
                                        "market.incompatible.python-version-mismatch",
                                        spec,
                                        detail.actualValue().orElseThrow())
                                : i18n.text("market.incompatible.python-generic");
                    default -> i18n.text("market.incompatible.python-generic");
                };
            }
        };
    }
    /**
     * Formats a localized detailed Python guidance description for the market detail banner.
     *
     * @param i18n the i18n
     * @param detail the detail
     * @return the result
     */
    public static String formatPythonGuidanceDetail(final PluginLocalization i18n, final CompatibilityDetail detail) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(detail, "detail");
        final String spec = detail.requiredValue().orElse("");
        return switch (detail.code()) {
            case PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE ->
                spec.isBlank()
                        ? i18n.text("plugins.result.python-runtime-unavailable")
                        : i18n.format("market.python.guidance.runtime", spec);
            case PythonInterpreterPreflight.CODE_VERSION_UNAVAILABLE ->
                spec.isBlank()
                        ? i18n.text("plugins.result.python-version-unavailable")
                        : i18n.format("market.python.guidance.version-unknown", spec);
            case PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE ->
                (!spec.isBlank() && detail.actualValue().isPresent())
                        ? i18n.format(
                                "market.python.guidance.version-mismatch",
                                spec,
                                detail.actualValue().orElseThrow())
                        : i18n.text("plugins.result.python-version-incompatible");
            default -> i18n.text("plugins.result.python-version-incompatible");
        };
    }
    /**
     * Formats the localized explanation body for one coordinated update plan row.
     *
     * @param i18n the i18n
     * @param row the row
     * @return the result
     */
    public static String formatCoordinatedUpdateNote(final PluginLocalization i18n, final PluginUpdateRow row) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(row, "row");
        final ExplanationReason reason = row.explanationReason().orElseGet(() -> defaultReasonFor(row.status()));
        return switch (reason) {
            case THIRD_PARTY_UNMANAGED -> i18n.text("updates.plugins.note.third_party_unmanaged");
            case NO_CATALOG_ENTRY -> i18n.text("updates.plugins.note.no_catalog_entry");
            case DUAL_COMPATIBLE -> i18n.text("updates.plugins.note.dual_compatible");
            case UP_TO_DATE -> i18n.text("updates.plugins.note.up_to_date");
            case FUTURE_ONLY_ROLLBACK_UNSAFE -> i18n.text("updates.plugins.note.future_only_rollback_unsafe");
            case TARGET_API_INCOMPATIBLE ->
                row.targetApiVersion().isPresent()
                        ? i18n.format(
                                "updates.plugins.note.target_api_incompatible",
                                row.targetApiVersion().orElseThrow())
                        : i18n.text("updates.plugins.note.target_api_incompatible_generic");
        };
    }

    private static ExplanationReason defaultReasonFor(final CompatibilityStatus status) {
        if (status == null) {
            return ExplanationReason.UP_TO_DATE;
        }
        return switch (status) {
            case DUAL_COMPATIBLE -> ExplanationReason.DUAL_COMPATIBLE;
            case FUTURE_ONLY -> ExplanationReason.FUTURE_ONLY_ROLLBACK_UNSAFE;
            case TARGET_INCOMPATIBLE -> ExplanationReason.TARGET_API_INCOMPATIBLE;
            case UP_TO_DATE -> ExplanationReason.UP_TO_DATE;
            case NOT_OFFICIAL -> ExplanationReason.THIRD_PARTY_UNMANAGED;
        };
    }

    private static boolean isGenericDiagnosticCode(final String code) {
        return "PLUGIN_DOWNLOAD_FAILED".equals(code)
                || "PLUGIN_DOWNLOAD_IO_FAILED".equals(code)
                || "PLUGIN_OPERATION_FAILED".equals(code)
                || "PLUGIN_OPERATION_REJECTED".equals(code);
    }
}
