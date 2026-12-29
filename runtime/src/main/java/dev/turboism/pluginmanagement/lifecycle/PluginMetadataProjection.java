package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.core.descriptor.ShellManifest;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import dev.turboism.internal.core.CorePluginManagement.Author;
import dev.turboism.internal.core.CorePluginManagement.Dependency;
import dev.turboism.internal.core.CorePluginManagement.EventExport;
import dev.turboism.internal.core.CorePluginManagement.EventImport;
import dev.turboism.internal.core.CorePluginManagement.FailureDiagnostic;
import dev.turboism.internal.core.CorePluginManagement.Permission;
import dev.turboism.internal.core.CorePluginManagement.PluginDetails;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Pure projection helpers mapping runtime state and core shell descriptors to management views. */
public final class PluginMetadataProjection {
    private PluginMetadataProjection() {}

    /**
     * Overlays a recorded load failure code or failure detail onto a discovered plugin summary.
     *
     * @param plugin base plugin summary
     * @param failureCodes machine-readable failure codes by plugin ID
     * @param failures human-readable failure details by plugin ID
     * @return updated plugin summary reflecting load failure state if present
     */
    public static PluginInfo withLoadFailureState(
            final PluginInfo plugin, final Map<String, String> failureCodes, final Map<String, String> failures) {
        final String code = failureCodes == null ? null : failureCodes.get(plugin.id());
        final String detail = failures == null ? null : failures.get(plugin.id());
        final String resolvedState;
        if (code != null && !code.isBlank()) {
            resolvedState = code.strip();
        } else if (detail != null && !detail.isBlank()) {
            resolvedState = PluginLifecycleState.LOAD_FAILED.name();
        } else {
            return plugin;
        }
        final FailureDiagnostic diagnostic = FailureDiagnostic.from(resolvedState, detail);
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                resolvedState,
                plugin.desiredState(),
                plugin.core(),
                plugin.pendingOperation(),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics(),
                Optional.of(diagnostic));
    }

    /**
     * Projects desired enabled/disabled state and optional pending operation label onto a plugin summary.
     *
     * @param plugin base plugin summary
     * @param disabled set of disabled plugin IDs
     * @param pendingOperation optional pending operation label, or {@code null}
     * @return updated plugin summary
     */
    public static PluginInfo withDesired(
            final PluginInfo plugin, final Set<String> disabled, final String pendingOperation) {
        final String desired = plugin.core() || !disabled.contains(plugin.id()) ? "ENABLED" : "DISABLED";
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                plugin.effectiveState(),
                desired,
                plugin.core(),
                Optional.ofNullable(pendingOperation),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics(),
                plugin.failureDiagnostic());
    }

    /**
     * Marks a plugin summary as the protected core framework component.
     *
     * @param plugin base plugin summary
     * @return copy with {@code core = true}
     */
    public static PluginInfo withCoreFlag(final PluginInfo plugin) {
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                plugin.effectiveState(),
                plugin.desiredState(),
                true,
                plugin.pendingOperation(),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics(),
                plugin.failureDiagnostic());
    }

    /**
     * Builds the synthetic {@link PluginInfo} entry representing the built-in Turboism core shell.
     *
     * @return core framework plugin summary
     */
    public static PluginInfo corePlugin() {
        final PluginDescriptor shell = ShellManifest.descriptor();
        return new PluginInfo(
                shell.id(),
                shell.name(),
                shell.version(),
                shell.description(),
                PluginLifecycleState.ENABLED.name(),
                "ENABLED",
                true,
                Optional.empty(),
                shell.category().orElse("system"),
                shell.tags(),
                shell.authors().stream()
                        .map(author -> new Author(author.name(), author.email()))
                        .toList());
    }

    /**
     * Builds full {@link PluginDetails} for the built-in Turboism core shell component.
     *
     * @param plugin summary for the core plugin
     * @return detailed descriptor view for the core component
     */
    public static PluginDetails coreDetails(final PluginInfo plugin) {
        final PluginDescriptor shell = ShellManifest.descriptor();
        return new PluginDetails(
                plugin,
                shell.turboismApi(),
                shell.authors().stream()
                        .map(author -> new Author(author.name(), author.email()))
                        .toList(),
                shell.license(),
                shell.website(),
                shell.dependencies().stream()
                        .map(dependency -> new Dependency(
                                dependency.id(),
                                dependency.type(),
                                dependency.version(),
                                dependency.ordering(),
                                dependency.reason()))
                        .toList(),
                shell.permissions().stream()
                        .map(permission -> new Permission(permission.id(), permission.scope(), permission.reason()))
                        .toList(),
                List.copyOf(shell.capabilities()),
                shell.environment().requiresCubism(),
                shell.environment().ui(),
                List.copyOf(shell.entrypoints()),
                List.copyOf(shell.resources()),
                shell.i18n().baseName(),
                List.copyOf(shell.i18n().locales()),
                shell.eventExports().stream()
                        .map(exported ->
                                new EventExport(exported.id(), exported.contractVersion(), exported.eventType()))
                        .toList(),
                shell.eventImports().stream()
                        .map(imported -> new EventImport(
                                imported.providerId(),
                                imported.eventId(),
                                imported.contractVersion(),
                                imported.eventType(),
                                imported.required()))
                        .toList(),
                Optional.empty(),
                false);
    }
}
