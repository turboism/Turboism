package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/**
 * Snapshot of the active Physics Simulator group selection and input/output parameter IDs.
 */
public record PhysicsSimulatorParameterState(
        String selectedGroupName, List<String> selectedGroupInputParameterIds, List<String> allOutputParameterIds) {

    public static final PhysicsSimulatorParameterState EMPTY =
            new PhysicsSimulatorParameterState("", List.of(), List.of());

    public PhysicsSimulatorParameterState {
        selectedGroupName = selectedGroupName == null ? "" : selectedGroupName;
        selectedGroupInputParameterIds =
                List.copyOf(Objects.requireNonNull(selectedGroupInputParameterIds, "selectedGroupInputParameterIds"));
        allOutputParameterIds = List.copyOf(Objects.requireNonNull(allOutputParameterIds, "allOutputParameterIds"));
    }
}
