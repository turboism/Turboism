package dev.turboism.plugin.parametersync.ui;

import dev.turboism.plugin.parametersync.domain.SyncMode;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Component;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Configures column widths, cell editors, and localized {@link SyncMode} renderers for the
 * parameter synchronization table.
 */
final class ParameterSyncTableConfigurator {

    private ParameterSyncTableConfigurator() {}

    /**
     * Applies column sizing and {@link SyncMode} editor/renderer bindings to {@code table}.
     *
     * @param table the parameter synchronization table
     * @param i18n localization bundle for mode labels
     */
    static void configure(final JTable table, final PluginLocalization i18n) {
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_SYNC).setMaxWidth(60);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_SYNC).setPreferredWidth(52);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_PARAMETER).setPreferredWidth(210);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_RANGE).setMaxWidth(120);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_RANGE).setPreferredWidth(105);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_CURRENT).setMaxWidth(90);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_CURRENT).setPreferredWidth(75);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_MODE).setPreferredWidth(135);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_RATIO).setMaxWidth(90);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_RATIO).setPreferredWidth(75);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_OFFSET).setMaxWidth(90);
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_OFFSET).setPreferredWidth(75);

        final JComboBox<SyncMode> modeCombo = new JComboBox<>(SyncMode.values());
        modeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SyncMode mode) {
                    setText(modeLabel(mode, i18n));
                }
                return this;
            }
        });
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_MODE).setCellEditor(new DefaultCellEditor(modeCombo));
        table.getColumnModel().getColumn(ParameterSyncDialog.COL_MODE).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(final Object value) {
                setText(value instanceof SyncMode mode ? modeLabel(mode, i18n) : ParameterSyncTableModel.UNSET_MARKER);
            }
        });
    }

    static String modeLabel(final SyncMode mode, final PluginLocalization i18n) {
        return switch (mode) {
            case NORMALIZED_RANGE -> i18n.text("dialog.mode.normalized_range");
            case NORMALIZED_INVERTED -> i18n.text("dialog.mode.normalized_inverted");
            case DIRECT -> i18n.text("dialog.mode.direct");
            case RATIO -> i18n.text("dialog.mode.ratio");
        };
    }
}
