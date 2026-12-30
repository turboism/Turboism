package dev.turboism.sdk.ui.context;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, generation-bound selection supplied to an object context-menu action.
 *
 * @param hostGeneration the host generation
 * @param documentId the document ID
 * @param location the location
 * @param items the items
 * @param physicsGroupId active physics group ID for physics-table menus, or empty string otherwise
 * @param selectedRowIndices zero-based selected row indices for physics-table menus, or empty list otherwise
 */
public record ContextMenuSelection(
        long hostGeneration,
        String documentId,
        ContextMenuRegistry.Location location,
        List<Item> items,
        String physicsGroupId,
        List<Integer> selectedRowIndices) {

    private static final String ROW_ID_SEPARATOR = ":";

    /**
     * Creates a validated {@code ContextMenuSelection} instance.
     *
     * @param hostGeneration the host generation
     * @param documentId the document ID
     * @param location the location
     * @param items the items
     * @param physicsGroupId active physics group ID, or empty string when not applicable
     * @param selectedRowIndices zero-based selected row indices, or empty list when not applicable
     */
    public ContextMenuSelection {
        documentId = ContextMenuContracts.requireText(documentId, "documentId");
        location = Objects.requireNonNull(location, "location");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        physicsGroupId = physicsGroupId == null ? "" : physicsGroupId.trim();
        selectedRowIndices = List.copyOf(Objects.requireNonNull(selectedRowIndices, "selectedRowIndices"));
        for (final Integer rowIndex : selectedRowIndices) {
            if (rowIndex == null || rowIndex < 0) {
                throw new IllegalArgumentException("selectedRowIndices must contain non-negative indices");
            }
        }
    }

    /**
     * Creates a standard object context-menu selection without physics-table metadata.
     *
     * @param hostGeneration the host generation
     * @param documentId the document ID
     * @param location the location
     * @param items the items
     */
    public ContextMenuSelection(
            final long hostGeneration,
            final String documentId,
            final ContextMenuRegistry.Location location,
            final List<Item> items) {
        this(hostGeneration, documentId, location, items, "", List.of());
    }

    /**
     * Builds a selection snapshot for a native Physics Settings table context menu.
     *
     * @param hostGeneration the host generation
     * @param documentId the document ID
     * @param location must be {@link ContextMenuRegistry.Location#PHYSICS_PENDULUM_TABLE} or
     *     {@link ContextMenuRegistry.Location#PHYSICS_OUTPUT_TABLE}
     * @param physicsGroupId active physics group ID, or empty string when unavailable
     * @param selectedRowIndices zero-based selected row indices in the table
     * @return immutable selection carrying both typed items and physics-table metadata
     */
    public static ContextMenuSelection forPhysicsTable(
            final long hostGeneration,
            final String documentId,
            final ContextMenuRegistry.Location location,
            final String physicsGroupId,
            final List<Integer> selectedRowIndices) {
        Objects.requireNonNull(location, "location");
        final ContextMenuRegistry.ObjectKind rowKind =
                switch (location) {
                    case PHYSICS_PENDULUM_TABLE -> ContextMenuRegistry.ObjectKind.PHYSICS_PENDULUM_ROW;
                    case PHYSICS_OUTPUT_TABLE -> ContextMenuRegistry.ObjectKind.PHYSICS_OUTPUT_ROW;
                    default -> throw new IllegalArgumentException("location is not a physics table: " + location);
                };
        final String normalizedGroupId = physicsGroupId == null ? "" : physicsGroupId.trim();
        final List<Integer> rows = List.copyOf(Objects.requireNonNull(selectedRowIndices, "selectedRowIndices"));
        final List<Item> items = new ArrayList<>(rows.size());
        for (final Integer rowIndex : rows) {
            if (rowIndex == null || rowIndex < 0) {
                throw new IllegalArgumentException("selectedRowIndices must contain non-negative indices");
            }
            final String itemId = normalizedGroupId.isEmpty()
                    ? Integer.toString(rowIndex)
                    : normalizedGroupId + ROW_ID_SEPARATOR + rowIndex;
            items.add(new Item(rowKind, itemId));
        }
        return new ContextMenuSelection(hostGeneration, documentId, location, items, normalizedGroupId, rows);
    }

    /**
     * One selected Editor object, identified by kind and id rather than by a native handle.
     *
     * @param kind what sort of object was selected
     * @param id the host's identifier for it; never blank
     */
    public record Item(ContextMenuRegistry.ObjectKind kind, String id) {
        /**
         * Creates a new {@code Item} instance.
         *
         * @param kind the kind
         * @param id the ID
         */
        public Item {
            kind = Objects.requireNonNull(kind, "kind");
            id = ContextMenuContracts.requireText(id, "id");
        }
    }
}
