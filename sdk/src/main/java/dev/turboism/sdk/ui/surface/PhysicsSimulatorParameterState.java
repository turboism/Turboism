package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/**
 * Snapshot of the active Physics Simulator group selection and input/output parameter IDs.
 *
 * @param selectedGroupName the currently selected physics group name, normalized to empty when {@code null}
 * @param selectedGroupInputParameterIds ordered input parameter identifiers for the selected group
 * @param allOutputParameterIds ordered output parameter identifiers across all physics groups
 */
public record PhysicsSimulatorParameterState(
        String selectedGroupName, List<String> selectedGroupInputParameterIds, List<String> allOutputParameterIds) {

    /** Empty state representing no active group or parameter bindings. */
    public static final PhysicsSimulatorParameterState EMPTY =
            new PhysicsSimulatorParameterState("", List.of(), List.of());

    /**
     * Normalizes group name and defensively copies parameter identifier lists.
     *
     * @param selectedGroupName the currently selected physics group name, normalized to empty when {@code null}
     * @param selectedGroupInputParameterIds ordered input parameter identifiers for the selected group
     * @param allOutputParameterIds ordered output parameter identifiers across all physics groups
     */
    public PhysicsSimulatorParameterState {
        selectedGroupName = selectedGroupName == null ? "" : selectedGroupName;
        selectedGroupInputParameterIds =
                List.copyOf(Objects.requireNonNull(selectedGroupInputParameterIds, "selectedGroupInputParameterIds"));
        allOutputParameterIds = List.copyOf(Objects.requireNonNull(allOutputParameterIds, "allOutputParameterIds"));
    }
}
