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

    /** Returns the logical surface identifier, such as {@link HostPanelSurfaceService#PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID}. */
    String surfaceId();

    /**
     * Attaches plugin-defined sections to {@code position} and notifies {@code onSectionHeaderClick}
     * with the section id whenever a clickable section header is left-clicked.
     */
    Registration attachSectionedContent(
            SlotPosition position, List<HostPanelSection> sections, Consumer<String> onSectionHeaderClick);

    /** Replaces the sections rendered for an active attachment handle. */
    void updateSectionedContent(Registration handle, List<HostPanelSection> sections);

    /** Returns the latest Physics Simulator parameter state when this surface backs the simulator. */
    Optional<PhysicsSimulatorParameterState> physicsParameterState();

    /** Subscribes to Physics Simulator group and input/output parameter state updates. */
    Registration subscribePhysicsParameterState(Consumer<PhysicsSimulatorParameterState> listener);
}
