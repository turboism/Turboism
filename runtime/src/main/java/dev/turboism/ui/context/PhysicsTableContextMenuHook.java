package dev.turboism.ui.context;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * Attaches reversible Swing popup-menu augmentation to Cubism Physics Settings tables.
 *
 * <p>Cubism installs persistent {@link JPopupMenu} instances via
 * {@link JTable#setComponentPopupMenu(JPopupMenu)}. This hook augments the popup immediately before
 * display and strips tagged plugin items on close so the native popup never duplicates entries.</p>
 */
public final class PhysicsTableContextMenuHook {

    static final String CONTRIBUTED_ENTRY_MARKER = "turboism.context-menu.physics-table-entry";
    private static final String HOOK_INSTALLED_MARKER = "turboism.context-menu.physics-table-hook";
    private static final String DIAGNOSTIC_COMPONENT = "context-menu";
    private static final String AUGMENT_FAILED_MESSAGE = "Physics table context-menu augmentation failed safely";

    private PhysicsTableContextMenuHook() {}

    /**
     * Attaches a popup listener to {@code table}'s component popup menu if one is present.
     *
     * @param table native Physics Settings table
     * @param location target {@link Location} ({@code PHYSICS_PENDULUM_TABLE} or {@code PHYSICS_OUTPUT_TABLE})
     * @param selectedGroupIdSupplier resolves the active physics group ID at popup-show time
     * @return {@code true} if the hook attached or was already installed, {@code false} if no popup exists
     */
    public static boolean attach(
            final JTable table, final Location location, final Supplier<String> selectedGroupIdSupplier) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(selectedGroupIdSupplier, "selectedGroupIdSupplier");
        if (location != Location.PHYSICS_PENDULUM_TABLE && location != Location.PHYSICS_OUTPUT_TABLE) {
            throw new IllegalArgumentException("unsupported physics table location: " + location);
        }
        final JPopupMenu popup = table.getComponentPopupMenu();
        if (popup == null) {
            return false;
        }
        if (Boolean.TRUE.equals(popup.getClientProperty(HOOK_INSTALLED_MARKER))) {
            return true;
        }
        popup.putClientProperty(HOOK_INSTALLED_MARKER, Boolean.TRUE);
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {
                removeContributedEntries(popup);
                try {
                    final String groupId = selectedGroupIdSupplier.get();
                    final List<Integer> selectedRows = snapshotSelectedRows(table);
                    NativeObjectContextMenuBridge.augment(
                            popup, location.name(), new PhysicsTableMenuSource(groupId, selectedRows));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            DIAGNOSTIC_COMPONENT, AUGMENT_FAILED_MESSAGE, failure);
                }
            }

            @Override
            public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {
                removeContributedEntries(popup);
            }

            @Override
            public void popupMenuCanceled(final PopupMenuEvent event) {
                removeContributedEntries(popup);
            }
        });
        return true;
    }

    /** Removes every Turboism-tagged menu component previously added to a persistent popup menu. */
    static void removeContributedEntries(final JPopupMenu popup) {
        if (popup == null) {
            return;
        }
        boolean removed = false;
        for (int index = popup.getComponentCount() - 1; index >= 0; index--) {
            final Component child = popup.getComponent(index);
            if (child instanceof JComponent swingChild
                    && Boolean.TRUE.equals(swingChild.getClientProperty(CONTRIBUTED_ENTRY_MARKER))) {
                popup.remove(index);
                removed = true;
            }
        }
        if (removed) {
            popup.revalidate();
            popup.repaint();
        }
    }

    private static List<Integer> snapshotSelectedRows(final JTable table) {
        final int[] rawRows = table.getSelectedRows();
        final List<Integer> rows = new ArrayList<>(rawRows.length);
        for (final int row : rawRows) {
            if (row >= 0) {
                rows.add(row);
            }
        }
        return rows;
    }
}
