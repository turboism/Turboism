package dev.turboism.sdk.ui.context;

import java.util.List;
import java.util.Objects;

/**
 * Immutable, generation-bound selection supplied to an object context-menu action.
 *
 * @param hostGeneration the host generation
 * @param documentId the document ID
 * @param location the location
 * @param items the items
 */
public record ContextMenuSelection(
        long hostGeneration, String documentId, ContextMenuRegistry.Location location, List<Item> items) {
    /**
     * Creates a new {@code ContextMenuSelection} instance.
     *
     * @param hostGeneration the host generation
     * @param documentId the document ID
     * @param location the location
     * @param items the items
     */
    public ContextMenuSelection {
        documentId = ContextMenuContracts.requireText(documentId, "documentId");
        location = Objects.requireNonNull(location, "location");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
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
