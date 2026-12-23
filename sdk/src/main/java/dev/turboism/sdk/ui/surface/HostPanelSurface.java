package dev.turboism.sdk.ui.surface;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Live handle to one native host panel surface where plugins can mount custom sections, embed
 * native parameter rows, and observe simulator parameter state.
 */
@CubismEditor
public interface HostPanelSurface {

    /**
     * Returns the logical surface identifier, such as {@link HostPanelSurfaceService#PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID}.
     *
     * @return the logical surface identifier
     */
    String surfaceId();

    /**
     * Attaches plugin-defined sections to {@code position} and notifies {@code onSectionHeaderClick}
     * with the section id whenever a clickable section header is left-clicked.
     *
     * @param position the slot position around the host panel
     * @param sections the initial sections to mount
     * @param onSectionHeaderClick callback invoked with the clicked section id, may be {@code null}
     * @return a registration handle that detaches the mounted content when closed
     */
    Registration attachSectionedContent(
            SlotPosition position, List<HostPanelSection> sections, Consumer<String> onSectionHeaderClick);

    /**
     * Replaces the sections rendered for an active attachment handle.
     *
     * @param handle the registration returned by {@link #attachSectionedContent}
     * @param sections the replacement sections to render
     */
    void updateSectionedContent(Registration handle, List<HostPanelSection> sections);

    /**
     * Returns the latest Physics Simulator parameter state when this surface backs the simulator.
     *
     * @return the current simulator parameter state, or empty when unavailable
     */
    Optional<PhysicsSimulatorParameterState> physicsParameterState();

    /**
     * Subscribes to Physics Simulator group and input/output parameter state updates.
     *
     * @param listener callback notified whenever the simulator parameter state changes
     * @return a registration handle that unsubscribes the listener when closed
     */
    Registration subscribePhysicsParameterState(Consumer<PhysicsSimulatorParameterState> listener);
}
