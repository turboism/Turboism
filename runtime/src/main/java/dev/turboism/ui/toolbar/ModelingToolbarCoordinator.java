package dev.turboism.ui.toolbar;

import dev.turboism.sdk.plugin.Registration;

/**
 * Toolbar-facing coordinator contract for custom modeling tools.
 *
 * <p>Decouples {@code dev.turboism.ui.toolbar} from {@code dev.turboism.adapter.cubism.modeling}
 * so main-toolbar host operations reconcile selection state without reaching upward into adapters.</p>
 */
public interface ModelingToolbarCoordinator {

    /**
     * Toggles the modeling tool owned by the supplied plugin generation.
     *
     * @param pluginId identifier of the owning plugin
     * @param pluginGeneration generation of the owning plugin instance
     * @param toolId identifier of the modeling tool to toggle
     */
    void toggle(String pluginId, long pluginGeneration, String toolId);

    /**
     * Reports whether the identified modeling tool is currently active.
     *
     * @param pluginId identifier of the owning plugin
     * @param pluginGeneration generation of the owning plugin instance
     * @param toolId identifier of the modeling tool to query
     * @return {@code true} if the specified tool is currently active
     */
    boolean isActive(String pluginId, long pluginGeneration, String toolId);

    /**
     * Reports whether ordinary mode contains an eligible selection for custom modeling tools.
     *
     * @return {@code true} if custom modeling tools are currently eligible
     */
    boolean isEligible();

    /**
     * Registers a listener invoked whenever active tool or eligibility state changes.
     *
     * @param listener callback to invoke on state changes
     * @return registration handle that detaches the listener when closed
     */
    Registration onStateChanged(Runnable listener);
}
