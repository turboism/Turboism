package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.internal.core.CorePluginManagement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Filtered batch target plugin IDs with core-component tracking and summary formatting.
 *
 * @param ids non-core, non-blank plugin IDs in deterministic insertion order
 * @param sawCore whether the core plugin ID appeared in the raw input collection
 */
public record BatchTargets(Set<String> ids, boolean sawCore) {

    /**
     * Collects non-core target plugin IDs from a user-supplied collection.
     *
     * @param pluginIds raw plugin IDs
     * @return filtered batch targets
     */
    public static BatchTargets collectNonCore(final Collection<String> pluginIds) {
        if (pluginIds == null || pluginIds.isEmpty()) {
            return new BatchTargets(Set.of(), false);
        }
        final LinkedHashSet<String> targetIds = new LinkedHashSet<>();
        boolean sawCore = false;
        for (final String pluginId : pluginIds) {
            if (pluginId == null || pluginId.isBlank()) {
                continue;
            }
            if (CorePluginManagement.CORE_PLUGIN_ID.equals(pluginId)) {
                sawCore = true;
                continue;
            }
            targetIds.add(pluginId);
        }
        return new BatchTargets(targetIds, sawCore);
    }

    /**
     * Formats a human-readable batch operation summary string.
     *
     * @param verb action verb prefix (e.g. {@code "Enable"}, {@code "Uninstall"})
     * @param appliedCount count of plugins applied immediately
     * @param pendingCount count of plugins awaiting restart
     * @param failedCount count of plugins that failed
     * @return formatted summary sentence
     */
    public static String formatBatchSummary(
            final String verb, final int appliedCount, final int pendingCount, final int failedCount) {
        final List<String> parts = new ArrayList<>();
        if (appliedCount > 0) {
            parts.add(appliedCount + " applied immediately");
        }
        if (pendingCount > 0) {
            parts.add(pendingCount + " pending restart");
        }
        if (failedCount > 0) {
            parts.add(failedCount + " failed");
        }
        return verb + " batch completed: " + String.join(", ", parts) + ".";
    }
}
