package dev.turboism.ui.context;

import java.util.List;
import java.util.Objects;

/**
 * Snapshot passed through {@link NativeObjectContextMenuBridge} when a native Physics Settings
 * table popup menu opens.
 *
 * @param physicsGroupId active physics group ID, or empty string when unavailable
 * @param selectedRowIndices zero-based selected row indices in the table
 */
public record PhysicsTableMenuSource(String physicsGroupId, List<Integer> selectedRowIndices) {

    /**
     * Validates and defensively copies the physics-table selection snapshot.
     *
     * @param physicsGroupId active physics group ID, or empty string when unavailable
     * @param selectedRowIndices zero-based selected row indices in the table
     */
    public PhysicsTableMenuSource {
        physicsGroupId = physicsGroupId == null ? "" : physicsGroupId.trim();
        selectedRowIndices = List.copyOf(Objects.requireNonNull(selectedRowIndices, "selectedRowIndices"));
        for (final Integer rowIndex : selectedRowIndices) {
            if (rowIndex == null || rowIndex < 0) {
                throw new IllegalArgumentException("selectedRowIndices must contain non-negative indices");
            }
        }
    }
}
