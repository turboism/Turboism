package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/**
 * Snapshot of the active Physics Simulator group selection, parameter bindings, and settings revision.
 *
 * @param selectedGroupName the currently selected physics group name, normalized to empty when {@code null}
 * @param selectedGroupInputParameterIds ordered input parameter identifiers for the selected group
 * @param allOutputParameterIds ordered output parameter identifiers across all physics groups
 * @param selectedGroupId the currently selected physics group identifier, normalized to empty when {@code null}
 * @param settingsRevision lightweight fingerprint of the selected group's inputs, pendulum vertices, and outputs
 */
public record PhysicsSimulatorParameterState(
        String selectedGroupName,
        List<String> selectedGroupInputParameterIds,
        List<String> allOutputParameterIds,
        String selectedGroupId,
        String settingsRevision) {

    /** Empty state representing no active group or parameter bindings. */
    public static final PhysicsSimulatorParameterState EMPTY =
            new PhysicsSimulatorParameterState("", List.of(), List.of(), "", "");

    /**
     * Backward-compatible constructor omitting group ID and settings revision.
     *
     * @param selectedGroupName the currently selected physics group name, normalized to empty when {@code null}
     * @param selectedGroupInputParameterIds ordered input parameter identifiers for the selected group
     * @param allOutputParameterIds ordered output parameter identifiers across all physics groups
     */
    public PhysicsSimulatorParameterState(
            final String selectedGroupName,
            final List<String> selectedGroupInputParameterIds,
            final List<String> allOutputParameterIds) {
        this(selectedGroupName, selectedGroupInputParameterIds, allOutputParameterIds, "", "");
    }

    /**
     * Normalizes group metadata and defensively copies parameter identifier lists.
     *
     * @param selectedGroupName the currently selected physics group name, normalized to empty when {@code null}
     * @param selectedGroupInputParameterIds ordered input parameter identifiers for the selected group
     * @param allOutputParameterIds ordered output parameter identifiers across all physics groups
     * @param selectedGroupId the currently selected physics group identifier, normalized to empty when {@code null}
     * @param settingsRevision lightweight fingerprint of the selected group's physics settings
     */
    public PhysicsSimulatorParameterState {
        selectedGroupName = selectedGroupName == null ? "" : selectedGroupName;
        selectedGroupInputParameterIds =
                List.copyOf(Objects.requireNonNull(selectedGroupInputParameterIds, "selectedGroupInputParameterIds"));
        allOutputParameterIds = List.copyOf(Objects.requireNonNull(allOutputParameterIds, "allOutputParameterIds"));
        selectedGroupId = selectedGroupId == null ? "" : selectedGroupId;
        settingsRevision = settingsRevision == null ? "" : settingsRevision;
    }
}
