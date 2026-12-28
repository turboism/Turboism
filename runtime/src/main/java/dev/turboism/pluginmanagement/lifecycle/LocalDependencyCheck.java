package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of checking a local plugin descriptor's required dependencies against installed plugins.
 *
 * @param satisfied whether all required dependencies are present and version-compatible
 * @param requiresRestartForDependency whether any required dependency is currently pending install
 * @param rejection rejection result when {@code satisfied} is {@code false}, otherwise {@code null}
 */
public record LocalDependencyCheck(boolean satisfied, boolean requiresRestartForDependency, OperationResult rejection) {

    /**
     * Validates that all required dependencies declared in {@code descriptor} are satisfied by {@code installed}.
     *
     * @param descriptor descriptor of the candidate plugin package
     * @param installed currently known installed and pending plugins
     * @return dependency check result
     */
    public static LocalDependencyCheck evaluate(final PluginDescriptor descriptor, final List<PluginInfo> installed) {
        final List<PluginDescriptor.DependencyRef> deps = descriptor.dependencies();
        if (deps == null || deps.isEmpty()) {
            return new LocalDependencyCheck(true, false, null);
        }
        final Map<String, PluginInfo> byId = new HashMap<>();
        for (final PluginInfo info : installed) {
            byId.put(info.id(), info);
        }
        boolean pendingDep = false;
        for (final PluginDescriptor.DependencyRef dep : deps) {
            if (!"required".equalsIgnoreCase(dep.type())) {
                continue;
            }
            final VersionRange range;
            try {
                range = VersionRange.parse(dep.version());
            } catch (IllegalArgumentException invalid) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Plugin declares an invalid required dependency version range for " + dep.id() + ": "
                                        + dep.version()));
            }
            final PluginInfo present = byId.get(dep.id());
            if (present == null) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_MISSING",
                                "Missing required dependency " + dep.id() + " " + dep.version()
                                        + ". Install it from the Plugin Market first."));
            }
            final PluginVersion presentVersion;
            try {
                presentVersion = PluginVersion.parse(present.version());
            } catch (IllegalArgumentException invalid) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Required dependency " + dep.id() + " has an unparsable version " + present.version()));
            }
            if (!range.contains(presentVersion)) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Required dependency " + dep.id() + " " + dep.version()
                                        + " is not satisfied by installed version " + presentVersion
                                        + ". Update it in the Plugin Market first."));
            }
            if ("NOT_INSTALLED".equalsIgnoreCase(present.effectiveState())) {
                pendingDep = true;
            }
        }
        return new LocalDependencyCheck(true, pendingDep, null);
    }
}
