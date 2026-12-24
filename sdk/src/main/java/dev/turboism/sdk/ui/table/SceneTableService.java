package dev.turboism.sdk.ui.table;

import java.util.List;
import java.util.Map;

/** Preview API for the native Scene palette table. */
public interface SceneTableService {

    /** Constant for scene table ID. */
    String SCENE_TABLE_ID = "scene";

    /**
     * Sets the header label of one column of the named table.
     *
     * @param tableId the table ID
     * @param columnId the column ID
     * @param label the label
     */
    void setHeader(String tableId, String columnId, String label);

    /**
     * Moves one item to {@code position} in the named table.
     *
     * @param tableId the table ID
     * @param itemId the item ID
     * @param position the position
     */
    void setItemPosition(String tableId, String itemId, int position);

    /**
     * Applies {@code itemIds} as the complete row order of the named table.
     *
     * @param tableId the table ID
     * @param itemIds the item IDs
     */
    default void setItemOrder(final String tableId, final List<String> itemIds) {
        for (int index = 0; index < itemIds.size(); index++) {
            setItemPosition(tableId, itemIds.get(index), index);
        }
    }

    /**
     * Enables native manual row dragging while the plugin is in manual-order mode.
     *
     * @param tableId the table ID
     * @param enabled the enabled
     */
    default void setManualReordering(final String tableId, final boolean enabled) {}

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns a fail-closed service: every call is a no-op.
     *
     * @return the unavailable
     */
    static SceneTableService unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Notification that a table column header was clicked.
     *
     * @param tableId the table ID
     * @param columnId the column ID
     */
    record HeaderClick(String tableId, String columnId) {}

    /**
     * Notification that manual dragging reordered items within one scope.
     *
     * @param tableId the table ID
     * @param scopeId the scope ID
     * @param itemIds the item IDs
     */
    record ItemOrderChanged(String tableId, String scopeId, List<String> itemIds) {
        /**
         * Creates a new {@code ItemOrderChanged} instance.
         *
         * @param tableId the table ID
         * @param scopeId the scope ID
         * @param itemIds the item IDs
         */
        public ItemOrderChanged {
            itemIds = List.copyOf(itemIds);
        }
    }

    /**
     * One table column descriptor.
     *
     * @param id the ID
     * @param label the label
     */
    record Column(String id, String label) {}

    /**
     * One table row: an item id plus cell text keyed by column id.
     *
     * @param id the ID
     * @param cells the cells
     */
    record Item(String id, Map<String, String> cells) {
        /**
         * Creates a new {@code Item} instance.
         *
         * @param id the ID
         * @param cells the cells
         */
        public Item {
            cells = Map.copyOf(cells);
        }
    }

    /**
     * Immutable snapshot of one table's columns and items within a scope.
     *
     * @param tableId the table ID
     * @param scopeId the scope ID
     * @param columns the columns
     * @param items the items
     */
    record TableSnapshot(String tableId, String scopeId, List<Column> columns, List<Item> items) {
        /**
         * Creates a new {@code TableSnapshot} instance.
         *
         * @param tableId the table ID
         * @param scopeId the scope ID
         * @param columns the columns
         * @param items the items
         */
        public TableSnapshot {
            scopeId = scopeId == null ? "" : scopeId;
            columns = List.copyOf(columns);
            items = List.copyOf(items);
        }

        /**
         * Creates a new {@code TableSnapshot} instance.
         *
         * @param tableId the table ID
         * @param columns the columns
         * @param items the items
         */
        public TableSnapshot(final String tableId, final List<Column> columns, final List<Item> items) {
            this(tableId, "", columns, items);
        }
    }

    /** Fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements SceneTableService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public void setHeader(final String tableId, final String columnId, final String label) {}

        @Override
        public void setItemPosition(final String tableId, final String itemId, final int position) {}

        @Override
        public void setManualReordering(final String tableId, final boolean enabled) {}
    }
}
