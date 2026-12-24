package dev.turboism.ui.toolbar;

import dev.turboism.sdk.plugin.Registration;

/**
 * Toolbar-facing coordinator contract for custom modeling tools.
 *
 * <p>Decouples {@code dev.turboism.ui.toolbar} from {@code dev.turboism.adapter.cubism.modeling}
 * so main-toolbar host operations reconcile selection state without reaching upward into adapters.</p>
 */
public interface ModelingToolbarCoordinator {

    /** Toggles the modeling tool owned by the supplied plugin generation. */
    void toggle(String pluginId, long pluginGeneration, String toolId);

    /** Reports whether the identified modeling tool is currently active. */
    boolean isActive(String pluginId, long pluginGeneration, String toolId);

    /** Reports whether ordinary mode contains an eligible selection for custom modeling tools. */
    boolean isEligible();

    /** Registers a listener invoked whenever active tool or eligibility state changes. */
    Registration onStateChanged(Runnable listener);
}
