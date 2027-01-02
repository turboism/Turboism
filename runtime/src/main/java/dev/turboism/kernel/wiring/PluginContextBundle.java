package dev.turboism.kernel.wiring;

import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.kernel.context.CorePluginContext;
import java.util.Objects;

/**
 * Assembled per-plugin context and associated lifecycle/localization resources created by
 * {@link KernelPluginContextFactory}.
 *
 * @param context the assembled plugin context
 * @param localization resolved plugin localization bundles
 * @param cleanupEvidence evidence collector bound to the plugin scope
 * @param eventOwner admitted event broker owner for this plugin generation
 */
public record PluginContextBundle(
        CorePluginContext context,
        RuntimePluginLocalization localization,
        CleanupEvidenceCollector cleanupEvidence,
        RuntimeEventBroker.Owner eventOwner) {
    /**
     * Validates that all bundle components are non-null.
     *
     * @param context the assembled plugin context
     * @param localization resolved plugin localization bundles
     * @param cleanupEvidence evidence collector bound to the plugin scope
     * @param eventOwner admitted event broker owner for this plugin generation
     */
    public PluginContextBundle {
        context = Objects.requireNonNull(context, "context");
        localization = Objects.requireNonNull(localization, "localization");
        cleanupEvidence = Objects.requireNonNull(cleanupEvidence, "cleanupEvidence");
        eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
    }
}
