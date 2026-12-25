package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.runtime.env.JavaRuntimeIdentity;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Collects redacted runtime diagnostics from shell services for the About dialog, clipboard copy,
 * pre-filled GitHub issue links, and Core Logs ZIP export.
 */
final class ShellDiagnostics {

    /** Strict upper bound for pre-filled GitHub issue URLs to avoid browser/OS truncation. */
    static final int MAX_ISSUE_URL_LENGTH = 4_000;

    private static final String UNKNOWN = "unknown";
    private static final String ISSUE_ZIP_ATTACHMENT_NOTE =
            "\n\n> Tip: Export and attach the redacted diagnostic ZIP bundle from **Turboism > Logs > Export Diagnostics (ZIP)**.";
    private static final String ISSUE_DESCRIPTION_SECTION =
            "### Description\n<!-- Describe what happened and steps to reproduce. -->\n\n";

    record PluginRecord(
            String id,
            String name,
            String version,
            String effectiveState,
            String desiredState,
            boolean core,
            String runtimeKind,
            Optional<String> pendingOperation) {
        PluginRecord {
            id = Objects.requireNonNull(id, "id");
            name = Objects.requireNonNull(name, "name");
            version = Objects.requireNonNull(version, "version");
            effectiveState = Objects.requireNonNull(effectiveState, "effectiveState");
            desiredState = Objects.requireNonNull(desiredState, "desiredState");
            runtimeKind = Objects.requireNonNull(runtimeKind, "runtimeKind");
            pendingOperation = Objects.requireNonNull(pendingOperation, "pendingOperation");
        }
    }

    record Snapshot(
            String turboismDisplayVersion,
            String turboismVersion,
            Optional<ShellServices.HostIdentity> hostIdentity,
            String osName,
            String osVersion,
            String osArch,
            String javaRuntime,
            String jvmMode,
            String gcMode,
            String memoryProfile,
            boolean reduceAutoBackup,
            String managedRuntimeState,
            List<PluginRecord> plugins) {
        Snapshot {
            turboismDisplayVersion = Objects.requireNonNullElse(turboismDisplayVersion, UNKNOWN);
            turboismVersion = Objects.requireNonNullElse(turboismVersion, UNKNOWN);
            hostIdentity = Objects.requireNonNull(hostIdentity, "hostIdentity");
            osName = Objects.requireNonNullElse(osName, UNKNOWN);
            osVersion = Objects.requireNonNullElse(osVersion, "");
            osArch = Objects.requireNonNullElse(osArch, UNKNOWN);
            javaRuntime = Objects.requireNonNullElse(javaRuntime, UNKNOWN);
            jvmMode = Objects.requireNonNullElse(jvmMode, UNKNOWN);
            gcMode = Objects.requireNonNullElse(gcMode, UNKNOWN);
            memoryProfile = Objects.requireNonNullElse(memoryProfile, UNKNOWN);
            managedRuntimeState = Objects.requireNonNullElse(managedRuntimeState, UNKNOWN);
            plugins = List.copyOf(Objects.requireNonNull(plugins, "plugins"));
        }

        /** Counts non-core plugins installed in the runtime. */
        int installedPluginCount() {
            int count = 0;
            for (final PluginRecord plugin : plugins) {
                if (!plugin.core()) {
                    count++;
                }
            }
            return count;
        }

        /** Formats Cubism Editor product, version, and build, or {@code unavailableLabel} when absent. */
        String cubismDisplay(final String unavailableLabel) {
            return hostIdentity
                    .map(id -> id.product() + " " + id.version() + " (build " + id.build() + ")")
                    .orElse(unavailableLabel);
        }

        /** Formats OS name, version, and architecture on one compact line. */
        String osDisplay() {
            final String versionSuffix = osVersion.isBlank() ? "" : " " + osVersion;
            return osName + versionSuffix + " (" + osArch + ")";
        }
    }

    private final ShellServices services;
    private final DiagnosticsRedactor redactor;
    private final Supplier<String> displayVersionSupplier;
    private final Supplier<String> semanticVersionSupplier;
    private final Supplier<String> javaRuntimeSupplier;

    ShellDiagnostics(final ShellServices services, final DiagnosticsRedactor redactor) {
        this(
                services,
                redactor,
                InfoWindows::frameworkDisplayVersion,
                InfoWindows::frameworkVersion,
                () -> JavaRuntimeIdentity.current().displayName());
    }

    ShellDiagnostics(
            final ShellServices services,
            final DiagnosticsRedactor redactor,
            final Supplier<String> displayVersionSupplier,
            final Supplier<String> semanticVersionSupplier,
            final Supplier<String> javaRuntimeSupplier) {
        this.services = Objects.requireNonNull(services, "services");
        this.redactor = Objects.requireNonNull(redactor, "redactor");
        this.displayVersionSupplier = Objects.requireNonNull(displayVersionSupplier, "displayVersionSupplier");
        this.semanticVersionSupplier = Objects.requireNonNull(semanticVersionSupplier, "semanticVersionSupplier");
        this.javaRuntimeSupplier = Objects.requireNonNull(javaRuntimeSupplier, "javaRuntimeSupplier");
    }

    /** Creates a collector bound to the live shell services and current environment redactor. */
    static ShellDiagnostics forServices(final ShellServices services) {
        return new ShellDiagnostics(services, DiagnosticsRedactor.forCurrentEnvironment());
    }

    /** Creates a collector with unavailable service defaults for standalone tests. */
    static ShellDiagnostics unavailable() {
        final CorePluginManagement emptyPlugins = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of();
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String pluginId) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String pluginId, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
        return forServices(new ShellServices(RuntimeSettingsService.unavailable(), emptyPlugins));
    }

    DiagnosticsRedactor redactor() {
        return redactor;
    }

    /** Collects a point-in-time diagnostic snapshot from runtime services, failing soft per field. */
    Snapshot collect() {
        final String displayVersion = safeRead(displayVersionSupplier, UNKNOWN);
        final String semanticVersion = safeRead(semanticVersionSupplier, UNKNOWN);
        final String javaRuntime = safeRead(javaRuntimeSupplier, UNKNOWN);
        final String osName = System.getProperty("os.name", UNKNOWN);
        final String osVersion = System.getProperty("os.version", "");
        final String osArch = System.getProperty("os.arch", UNKNOWN);

        final CubismJvmSettingsService jvm = services.cubismJvmSettings();
        final String jvmMode = safeRead(() -> jvm.read().configValue(), UNKNOWN);
        final String gcMode = safeRead(() -> jvm.gcMode().configValue(), UNKNOWN);
        final String memoryProfile = safeRead(() -> jvm.memoryProfile().configValue(), UNKNOWN);
        final boolean reduceAutoBackup = safeRead(jvm::reduceAutoBackup, false);
        final String managedRuntimeState =
                safeRead(() -> jvm.managedRuntimeStatus().state().name(), UNKNOWN);

        final List<PluginRecord> pluginRecords = collectPlugins();
        return new Snapshot(
                displayVersion,
                semanticVersion,
                services.hostIdentity(),
                osName,
                osVersion,
                osArch,
                javaRuntime,
                jvmMode,
                gcMode,
                memoryProfile,
                reduceAutoBackup,
                managedRuntimeState,
                pluginRecords);
    }

    /** Formats a redacted Markdown environment summary for clipboard copy. */
    String formatSystemInfoMarkdown(final Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final StringBuilder out = new StringBuilder(512);
        appendEnvironmentMarkdown(out, snapshot);
        appendPluginsMarkdown(out, snapshot.plugins(), snapshot.plugins().size());
        return redactor.redact(out.toString());
    }

    /** Formats redacted plain-text metadata for {@code system-info.txt} inside the diagnostic ZIP. */
    String formatSystemInfoPlainText(final Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final StringBuilder out = new StringBuilder(512);
        out.append("Turboism Diagnostics\n");
        out.append("====================\n");
        out.append("Turboism: ").append(snapshot.turboismDisplayVersion()).append('\n');
        out.append("Turboism Version: ").append(snapshot.turboismVersion()).append('\n');
        out.append("Cubism Editor: ").append(snapshot.cubismDisplay(UNKNOWN)).append('\n');
        snapshot.hostIdentity()
                .flatMap(ShellServices.HostIdentity::date)
                .ifPresent(
                        date -> out.append("Cubism Release Date: ").append(date).append('\n'));
        out.append("OS: ").append(snapshot.osDisplay()).append('\n');
        out.append("Java Runtime: ").append(snapshot.javaRuntime()).append('\n');
        out.append("Launcher JVM: ").append(snapshot.jvmMode()).append('\n');
        out.append("GC Mode: ").append(snapshot.gcMode()).append('\n');
        out.append("Memory Profile: ").append(snapshot.memoryProfile()).append('\n');
        out.append("Reduce Auto-Backup: ").append(snapshot.reduceAutoBackup()).append('\n');
        out.append("Managed Runtime State: ")
                .append(snapshot.managedRuntimeState())
                .append('\n');
        out.append("Installed Plugins: ")
                .append(snapshot.installedPluginCount())
                .append('\n');
        for (final PluginRecord plugin : snapshot.plugins()) {
            out.append("  - ")
                    .append(plugin.id())
                    .append(" @ ")
                    .append(plugin.version())
                    .append(" [")
                    .append(plugin.effectiveState())
                    .append(", ")
                    .append(plugin.runtimeKind());
            if (plugin.core()) {
                out.append(", core");
            }
            plugin.pendingOperation().ifPresent(op -> out.append(", pending=").append(op));
            out.append("]\n");
        }
        return redactor.redact(out.toString());
    }

    /** Formats redacted issue Markdown for clipboard fallback when browser launch fails. */
    String formatIssueFallbackText(final Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final String body = ISSUE_DESCRIPTION_SECTION + formatSystemInfoMarkdown(snapshot) + ISSUE_ZIP_ATTACHMENT_NOTE;
        return redactor.redact(body);
    }

    /**
     * Builds a URL-encoded GitHub new-issue URL guaranteed to stay strictly under
     * {@link #MAX_ISSUE_URL_LENGTH} characters, truncating long plugin lists cleanly and appending
     * a reminder to attach the diagnostic ZIP bundle.
     */
    String buildGitHubIssueUrl(final Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final String basePrefix = TurboismEndpoints.GITHUB_NEW_ISSUE_URL + "?body=";
        final List<PluginRecord> plugins = snapshot.plugins();
        // Try progressively smaller plugin counts first so the URL stays readable and structured.
        for (int limit = plugins.size(); limit >= 0; limit--) {
            final StringBuilder body = new StringBuilder(512);
            body.append(ISSUE_DESCRIPTION_SECTION);
            appendEnvironmentMarkdown(body, snapshot);
            appendPluginsMarkdown(body, plugins, limit);
            body.append(ISSUE_ZIP_ATTACHMENT_NOTE);
            final String candidate = basePrefix + encodeQueryValue(redactor.redact(body.toString()));
            if (candidate.length() < MAX_ISSUE_URL_LENGTH) {
                return candidate;
            }
        }
        // Extreme fallback: trim the redacted body before the ZIP note so we never exceed 4,000 chars.
        final String noteEncoded = encodeQueryValue(ISSUE_ZIP_ATTACHMENT_NOTE);
        final int budgetForPrefix = MAX_ISSUE_URL_LENGTH - 1 - basePrefix.length() - noteEncoded.length();
        if (budgetForPrefix <= 0) {
            return TurboismEndpoints.GITHUB_NEW_ISSUE_URL;
        }
        final StringBuilder minimal = new StringBuilder(256);
        minimal.append(ISSUE_DESCRIPTION_SECTION);
        appendEnvironmentMarkdown(minimal, snapshot);
        final String redactedMinimal = redactor.redact(minimal.toString());
        final String trimmed = trimToEncodedBudget(redactedMinimal, budgetForPrefix);
        return basePrefix + encodeQueryValue(trimmed) + noteEncoded;
    }

    private List<PluginRecord> collectPlugins() {
        try {
            final List<CorePluginManagement.PluginInfo> raw = services.plugins().plugins();
            final List<PluginRecord> records = new ArrayList<>(raw.size());
            for (final CorePluginManagement.PluginInfo info : raw) {
                records.add(new PluginRecord(
                        info.id(),
                        info.name(),
                        info.version(),
                        info.effectiveState(),
                        info.desiredState(),
                        info.core(),
                        info.runtimeKind(),
                        info.pendingOperation()));
            }
            return List.copyOf(records);
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    private static void appendEnvironmentMarkdown(final StringBuilder out, final Snapshot snapshot) {
        out.append("### Environment\n");
        out.append("- **Turboism**: ").append(snapshot.turboismDisplayVersion()).append('\n');
        out.append("- **Cubism Editor**: ")
                .append(snapshot.cubismDisplay(UNKNOWN))
                .append('\n');
        out.append("- **OS**: ").append(snapshot.osDisplay()).append('\n');
        out.append("- **Java Runtime**: ").append(snapshot.javaRuntime()).append('\n');
        out.append("- **JVM / GC**: ")
                .append(snapshot.jvmMode())
                .append(" / ")
                .append(snapshot.gcMode())
                .append(" / memory=")
                .append(snapshot.memoryProfile())
                .append('\n');
    }

    private static void appendPluginsMarkdown(
            final StringBuilder out, final List<PluginRecord> plugins, final int maxDisplayed) {
        final int installedCount = (int) plugins.stream().filter(p -> !p.core()).count();
        out.append("\n### Plugins (").append(installedCount).append(" installed)\n");
        if (plugins.isEmpty()) {
            out.append("- None\n");
            return;
        }
        final int shown = Math.min(maxDisplayed, plugins.size());
        for (int index = 0; index < shown; index++) {
            final PluginRecord plugin = plugins.get(index);
            out.append("- `")
                    .append(plugin.id())
                    .append("` ")
                    .append(plugin.version())
                    .append(" (")
                    .append(plugin.effectiveState())
                    .append(", ")
                    .append(plugin.runtimeKind());
            if (plugin.core()) {
                out.append(", core");
            }
            plugin.pendingOperation().ifPresent(op -> out.append(", pending=").append(op));
            out.append(")\n");
        }
        final int omitted = plugins.size() - shown;
        if (omitted > 0) {
            out.append("- ... and ").append(omitted).append(" more (see attached diagnostic ZIP)\n");
        }
    }

    private static String encodeQueryValue(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String trimToEncodedBudget(final String text, final int maxEncodedChars) {
        int low = 0;
        int high = text.length();
        while (low < high) {
            final int mid = (low + high + 1) >>> 1;
            if (encodeQueryValue(text.substring(0, mid)).length() <= maxEncodedChars) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return text.substring(0, low);
    }

    private static <T> T safeRead(final Supplier<T> reader, final T fallback) {
        try {
            final T value = reader.get();
            return value == null ? fallback : value;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }
}
