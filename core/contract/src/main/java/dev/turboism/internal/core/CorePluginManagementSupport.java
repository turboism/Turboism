package dev.turboism.internal.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Package-private validation and factory helpers for {@link CorePluginManagement}. */
final class CorePluginManagementSupport {

    private CorePluginManagementSupport() {}

    static Optional<CorePluginManagement.PluginDetails> defaultDetails(
            final CorePluginManagement management, final String pluginId) {
        return management.plugins().stream()
                .filter(plugin -> plugin.id().equals(pluginId))
                .findFirst()
                .map(CorePluginManagement.PluginDetails::summary);
    }

    static void dispatchInstallPaths(
            final CorePluginManagement management,
            final List<Path> packagePaths,
            final Consumer<CorePluginManagement.OperationResult> completion) {
        Objects.requireNonNull(completion, "completion");
        if (packagePaths == null || packagePaths.isEmpty()) {
            completion.accept(CorePluginManagement.OperationResult.rejected(
                    "PLUGIN_INSTALL_CANCELLED", "No plugin packages were provided."));
            return;
        }
        if (packagePaths.size() == 1) {
            management.requestInstallPath(packagePaths.get(0), completion);
            return;
        }
        completion.accept(CorePluginManagement.OperationResult.rejected(
                "PLUGIN_OPERATION_UNAVAILABLE", "Direct local package installation is unavailable."));
    }

    static CorePluginManagement.FailureDiagnostic failureDiagnosticFrom(final String code, final String rawDetail) {
        if (rawDetail == null || rawDetail.isBlank()) {
            return new CorePluginManagement.FailureDiagnostic(code, code, Optional.empty());
        }
        final String normalizedDetail = rawDetail.strip();
        final String firstLine = normalizedDetail
                .lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse(code);
        return new CorePluginManagement.FailureDiagnostic(code, firstLine, Optional.of(normalizedDetail));
    }

    static Optional<String> normalizeOptionalDetail(final Optional<String> detail) {
        return detail == null ? Optional.empty() : detail.map(String::strip).filter(value -> !value.isBlank());
    }

    static CorePluginManagement.PluginDetails summaryDetails(final CorePluginManagement.PluginInfo plugin) {
        return new CorePluginManagement.PluginDetails(
                plugin,
                "",
                List.of(),
                "",
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                false,
                "none",
                List.of(),
                List.of(),
                "",
                List.of(),
                List.of(),
                List.of(),
                Optional.empty());
    }

    static String requireNonBlank(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static void validatePluginInfo(final String id, final String name, final String version) {
        requireNonBlank(id, "id");
        requireNonBlank(name, "name");
        requireNonBlank(version, "version");
    }

    static void validateStartupMetrics(final long loadMillis, final long edtCalls, final long edtWaitMillis) {
        if (loadMillis < 0L) throw new IllegalArgumentException("loadMillis must not be negative");
        if (edtCalls < 0L) throw new IllegalArgumentException("edtCalls must not be negative");
        if (edtWaitMillis < 0L) throw new IllegalArgumentException("edtWaitMillis must not be negative");
    }

    static void validateStartupSummary(
            final long loadWindowMillis, final long workerBusyMillis, final long edtWaitMillis) {
        if (loadWindowMillis < 0L) throw new IllegalArgumentException("loadWindowMillis must not be negative");
        if (workerBusyMillis < 0L) throw new IllegalArgumentException("workerBusyMillis must not be negative");
        if (edtWaitMillis < 0L) throw new IllegalArgumentException("edtWaitMillis must not be negative");
    }

    static void validateRestrictedModeStatus(final int pausedCount, final int restartRequiredCount) {
        if (pausedCount < 0) throw new IllegalArgumentException("pausedCount must not be negative");
        if (restartRequiredCount < 0) throw new IllegalArgumentException("restartRequiredCount must not be negative");
    }

    static void validateCubismCompatibility(
            final List<String> supportedVersions, final Optional<List<String>> fullFeatureVersions) {
        if (fullFeatureVersions.isPresent() && !supportedVersions.containsAll(fullFeatureVersions.orElseThrow())) {
            throw new IllegalArgumentException("Full-feature versions must be a subset of supported versions");
        }
    }

    static void validateEventImport(final String providerId, final String eventId) {
        requireNonBlank(providerId, "providerId");
        requireNonBlank(eventId, "eventId");
    }

    static void validateOperationResult(final String code, final String message) {
        requireNonBlank(code, "code");
        requireNonBlank(message, "message");
    }

    static String textOr(final String value, final String fallback) {
        return value == null ? fallback : value;
    }

    static String nonBlankOr(final String value, final String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    static <T> List<T> immutableList(final List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    static <T> Optional<T> optionalOrEmpty(final Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }
}
