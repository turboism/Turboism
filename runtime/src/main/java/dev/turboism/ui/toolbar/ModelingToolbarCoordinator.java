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
     * @param pluginId the owning plugin identifier
     * @param pluginGeneration the owning plugin load generation
     * @param toolId the modeling tool identifier to toggle
     */
    void toggle(String pluginId, long pluginGeneration, String toolId);

    /**
     * Reports whether the identified modeling tool is currently active.
     *
     * @param pluginId the owning plugin identifier
     * @param pluginGeneration the owning plugin load generation
     * @param toolId the modeling tool identifier to query
     * @return {@code true} when the tool is active
     */
    boolean isActive(String pluginId, long pluginGeneration, String toolId);

    /**
     * Reports whether ordinary mode contains an eligible selection for custom modeling tools.
     *
     * @return {@code true} when an eligible selection is active
     */
    boolean isEligible();

    /**
     * Registers a listener invoked whenever active tool or eligibility state changes.
     *
     * @param listener the callback to invoke on state changes
     * @return a registration handle that removes the listener when closed
     */
    Registration onStateChanged(Runnable listener);
}
