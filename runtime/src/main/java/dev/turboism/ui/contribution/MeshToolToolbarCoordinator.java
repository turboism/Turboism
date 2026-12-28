package dev.turboism.ui.contribution;

import dev.turboism.sdk.plugin.Registration;
import java.util.Optional;

/**
 * Toolbar-facing coordinator contract for custom mesh tools.
 *
 * <p>Decouples {@code dev.turboism.ui.mesh} from {@code dev.turboism.adapter.cubism.mesh} so
 * toolbar providers reconcile selection state without importing Cubism adapters.</p>
 */
public interface MeshToolToolbarCoordinator {

    /**
     * Records the active host generation for toolbar activation checks.
     *
     * @param hostGeneration the host generation
     */
    void replaceHostGeneration(long hostGeneration);

    /**
     * Registers a listener invoked whenever active tool state changes.
     *
     * @param listener the listener
     * @return the on state changed
     */
    Registration onStateChanged(Runnable listener);

    /**
     * Activates the tool owned by the supplied plugin generation.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     */
    void activate(String pluginId, long pluginGeneration, String toolId);

    /**
     * Deactivates the tool owned by the supplied plugin generation.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     */
    void deactivate(String pluginId, long pluginGeneration, String toolId);

    /**
     * Reports whether an exact mesh-editor session is currently open.
     *
     * @return {@code true} if has active session
     */
    boolean hasActiveSession();

    /**
     * Returns the identity of the active custom tool, if any.
     *
     * @return the active tool identity
     */
    Optional<ActiveToolIdentity> activeToolIdentity();

    /** Clears any active custom tool when the user switches to a native host tool. */
    void nativeToolActivated();

    /**
     * Identifies the currently active custom mesh tool without exposing adapter types.
     *
     * @param pluginId the plugin id
     * @param generation the generation
     * @param toolId the tool id
     */
    record ActiveToolIdentity(String pluginId, long generation, String toolId) {}
}
