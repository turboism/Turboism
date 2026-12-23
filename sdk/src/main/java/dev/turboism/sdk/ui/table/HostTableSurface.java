package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Live handle to one opened native host table that plugins may inspect, decorate, and mutate
 * transactionally.
 */
@CubismEditor
public interface HostTableSurface {

    /**
     * Returns the logical table identifier, such as {@link HostTableSurfaceService#PHYSICS_GROUPS_TABLE_ID}.
     *
     * @return the logical table identifier
     */
    String tableId();

    /**
     * Returns the active model or source-collection scope identifier for this table instance.
     *
     * @return the owning scope identifier
     */
    String scopeId();

    /**
     * Returns the current rows in display order.
     *
     * @return an immutable snapshot of table rows
     */
    List<HostTableRow> rows();

    /**
     * Installs a tri-state checkbox control on {@code columnIndex} and invokes {@code onClick} on
     * left click.
     *
     * @param columnIndex zero-based model column index for the header control
     * @param state initial visual checkbox state
     * @param onClick callback invoked when the user clicks the header checkbox
     * @return a registration handle that removes the header checkbox when closed
     */
    Registration setColumnHeaderCheckBox(int columnIndex, HeaderCheckState state, Runnable onClick);

    /**
     * Updates the visual state of an installed column header checkbox.
     *
     * @param columnIndex zero-based model column index for the header control
     * @param state new visual checkbox state
     */
    void updateColumnHeaderCheckBox(int columnIndex, HeaderCheckState state);

    /**
     * Subscribes to row enable-state changes on this table.
     *
     * @param listener callback notified with the updated row list
     * @return a registration handle that unsubscribes the listener when closed
     */
    Registration subscribeRowChanges(Consumer<List<HostTableRow>> listener);

    /**
     * Applies desired row enable flags atomically through the host transaction path.
     *
     * @param desiredStates map of row identifiers to target enabled flags
     */
    void applyRowEnabledStates(Map<String, Boolean> desiredStates);
}
