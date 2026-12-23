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

    /** Returns the logical table identifier, such as {@link HostTableSurfaceService#PHYSICS_GROUPS_TABLE_ID}. */
    String tableId();

    /** Returns the active model or source-collection scope identifier for this table instance. */
    String scopeId();

    /** Returns the current rows in display order. */
    List<HostTableRow> rows();

    /**
     * Installs a tri-state checkbox control on {@code columnIndex} and invokes {@code onClick} on
     * left click.
     */
    Registration setColumnHeaderCheckBox(int columnIndex, HeaderCheckState state, Runnable onClick);

    /** Updates the visual state of an installed column header checkbox. */
    void updateColumnHeaderCheckBox(int columnIndex, HeaderCheckState state);

    /** Subscribes to row enable-state changes on this table. */
    Registration subscribeRowChanges(Consumer<List<HostTableRow>> listener);

    /** Applies desired row enable flags atomically through the host transaction path. */
    void applyRowEnabledStates(Map<String, Boolean> desiredStates);
}
