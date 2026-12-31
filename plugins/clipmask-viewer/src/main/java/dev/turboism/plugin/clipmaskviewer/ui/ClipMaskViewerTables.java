package dev.turboism.plugin.clipmaskviewer.ui;

import dev.turboism.plugin.clipmaskviewer.domain.SelectionSyncGuard;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

/** Table construction and interaction wiring helpers for {@link ClipMaskViewerWindow}. */
final class ClipMaskViewerTables {

    /** Callbacks invoked by table selection, double-click, and popup interactions. */
    interface InteractionCallbacks {
        void onRowSelected(String guid);

        void onSelectionCleared();

        void onRowDoubleClicked(String guid);

        void onRowPopup(String guid, JTable table, int x, int y);
    }

    private ClipMaskViewerTables() {}

    /** Builds a styled viewer table with highlighted-row rendering and fixed column widths. */
    static JTable buildTable(final AbstractTableModel model) {
        final JTable table = new JTable(model);
        table.setRowHeight(22);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        final TableCellRenderer baseRenderer = table.getDefaultRenderer(Object.class);
        final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    final JTable table,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                final Component component =
                        baseRenderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                if (!isSelected
                        && model instanceof ClipMaskTableModels.MaskPrimaryTableModel mask
                        && mask.isRowHighlighted(table.convertRowIndexToModel(row))) {
                    ClipMaskViewerWindow.applyHighlightedRowColors(component, TurboismThemeTokens.colorMode(table));
                } else if (!isSelected
                        && model instanceof ClipMaskTableModels.UserPrimaryTableModel user
                        && user.isRowHighlighted(table.convertRowIndexToModel(row))) {
                    ClipMaskViewerWindow.applyHighlightedRowColors(component, TurboismThemeTokens.colorMode(table));
                }
                return component;
            }
        };
        renderer.setVerticalAlignment(JLabel.TOP);
        table.getColumnModel().getColumn(0).setCellRenderer(renderer);
        table.getColumnModel().getColumn(1).setCellRenderer(renderer);
        table.getColumnModel().getColumn(2).setCellRenderer(renderer);
        table.getColumnModel().getColumn(3).setCellRenderer(renderer);
        table.getColumnModel().getColumn(0).setPreferredWidth(200);
        table.getColumnModel().getColumn(1).setPreferredWidth(120);
        table.getColumnModel().getColumn(2).setPreferredWidth(90);
        table.getColumnModel().getColumn(3).setPreferredWidth(490);
        return table;
    }

    /** Wires selection, double-click, and popup menu listeners onto a viewer table. */
    static void wireInteractions(
            final JTable table,
            final SelectionSyncGuard selectionGuard,
            final Supplier<String> selectedGuidSupplier,
            final IntFunction<String> guidForModelRow,
            final InteractionCallbacks callbacks) {
        table.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || selectionGuard.isApplyingExternalSelection()) {
                return;
            }
            final String guid = selectedGuidSupplier.get();
            if (guid != null) {
                callbacks.onRowSelected(guid);
            } else {
                callbacks.onSelectionCleared();
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                maybeShowTablePopup(event);
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                maybeShowTablePopup(event);
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isRightMouseButton(event) || event.getClickCount() != 2) {
                    return;
                }
                final int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return;
                }
                final int modelRow = table.convertRowIndexToModel(viewRow);
                final String guid = guidForModelRow.apply(modelRow);
                if (guid != null) {
                    callbacks.onRowDoubleClicked(guid);
                }
            }

            private void maybeShowTablePopup(final MouseEvent event) {
                if (!event.isPopupTrigger()) {
                    return;
                }
                final int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return;
                }
                selectionGuard.runSuppressed(() -> table.setRowSelectionInterval(viewRow, viewRow));
                final int modelRow = table.convertRowIndexToModel(viewRow);
                final String guid = guidForModelRow.apply(modelRow);
                if (guid == null) {
                    return;
                }
                callbacks.onRowPopup(guid, table, event.getX(), event.getY());
            }
        });
    }
}
