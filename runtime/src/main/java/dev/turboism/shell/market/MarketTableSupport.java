package dev.turboism.shell.market;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntFunction;
import javax.swing.Icon;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Table model base, status cell renderer, and heart icon for the Plugin Market window. */
public final class MarketTableSupport {

    private MarketTableSupport() {}

    /** Base table model for the Plugin Market catalog table. */
    public abstract static class MarketTableModelBase extends AbstractTableModel {
        /** Localization helper for column headers and labels. */
        private final PluginLocalization i18n;

        /** Active UI locale used for catalog localization. */
        private final Locale currentLocale;

        /** Function mapping a category slug to its localized display name. */
        private final Function<String, String> localizeCategory;

        /** Function formatting a plugin market status for display. */
        private final Function<PluginMarketStatus, String> formatStatusText;

        /** Localized column header labels. */
        private final String[] columns;

        /** Catalog plugin rows currently displayed in the table. */
        private List<CatalogPlugin> pluginRows = List.of();

        /** Corresponding market status rows for each catalog plugin. */
        private List<PluginMarketStatus> statusRows = List.of();

        /**
         * Creates a market table model with localized column headers and cell formatters.
         *
         * @param i18n localization helper
         * @param currentLocale active UI locale
         * @param localizeCategory maps a category slug to its localized display name
         * @param formatStatusText formats a plugin market status for the status column
         */
        protected MarketTableModelBase(
                final PluginLocalization i18n,
                final Locale currentLocale,
                final Function<String, String> localizeCategory,
                final Function<PluginMarketStatus, String> formatStatusText) {
            this.i18n = i18n;
            this.currentLocale = currentLocale;
            this.localizeCategory = localizeCategory;
            this.formatStatusText = formatStatusText;
            this.columns = new String[] {
                i18n.text("plugins.details.name"),
                i18n.text("plugins.column.runtime"),
                i18n.text("plugins.details.version"),
                i18n.text("plugins.details.category"),
                i18n.text("plugins.details.author"),
                i18n.text("market.column.source"),
                i18n.text("plugins.details.state")
            };
        }

        /**
         * Replaces table rows from the given market snapshot and notifies table listeners.
         *
         * @param value updated market snapshot, or {@code null} to clear rows
         */
        protected final void updateRows(final MarketSnapshot value) {
            if (value == null) {
                pluginRows = List.of();
                statusRows = List.of();
            } else {
                pluginRows = value.catalog().plugins();
                statusRows = pluginRows.stream()
                        .map(p -> value.statuses().get(p.id()))
                        .toList();
            }
            fireTableDataChanged();
        }

        /**
         * Returns the catalog plugin at the specified model row index.
         *
         * @param row zero-based model row index
         * @return catalog plugin, or {@code null} if {@code row} is out of bounds
         */
        public final CatalogPlugin getPlugin(final int row) {
            return row >= 0 && row < pluginRows.size() ? pluginRows.get(row) : null;
        }

        /**
         * Returns the market status at the specified model row index.
         *
         * @param row zero-based model row index
         * @return market status, or {@code null} if {@code row} is out of bounds
         */
        public final PluginMarketStatus getStatus(final int row) {
            return row >= 0 && row < statusRows.size() ? statusRows.get(row) : null;
        }

        @Override
        public final int getRowCount() {
            return pluginRows.size();
        }

        @Override
        public final int getColumnCount() {
            return columns.length;
        }

        @Override
        public final String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public final Object getValueAt(final int rowIndex, final int columnIndex) {
            final CatalogPlugin p = pluginRows.get(rowIndex);
            final PluginMarketStatus st = statusRows.get(rowIndex);
            final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(p, currentLocale);

            return switch (columnIndex) {
                case 0 -> loc.name();
                case 1 ->
                    st.targetRelease()
                            .map(r -> r.isPython()
                                    ? i18n.text("plugins.runtime.python")
                                    : i18n.text("plugins.runtime.java"))
                            .orElse(i18n.text("plugins.runtime.java"));
                case 2 -> st.targetRelease().map(CatalogRelease::version).orElse("-");
                case 3 ->
                    st.targetRelease()
                            .map(r -> localizeCategory.apply(r.category()))
                            .orElse("-");
                case 4 -> p.author();
                case 5 -> p.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party");
                case 6 -> formatStatusText.apply(st);
                default -> "";
            };
        }
    }

    /** Table cell renderer that tints the status column according to each plugin's {@link StatusType}. */
    public static final class StatusCellRenderer extends DefaultTableCellRenderer {
        /** Lookup mapping a model row index to its market status. */
        private final IntFunction<PluginMarketStatus> statusLookup;

        /** Resolver mapping a status type and component to a foreground color. */
        private final BiFunction<StatusType, Component, Color> statusForeground;

        /**
         * Creates a status cell renderer.
         *
         * @param statusLookup maps a model row index to its {@link PluginMarketStatus}
         * @param statusForeground resolves the foreground color for a status type and table component
         */
        public StatusCellRenderer(
                final IntFunction<PluginMarketStatus> statusLookup,
                final BiFunction<StatusType, Component, Color> statusForeground) {
            this.statusLookup = statusLookup;
            this.statusForeground = statusForeground;
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable tbl,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            final Component c = super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, row, column);
            if (!isSelected) {
                final int modelRow = tbl.convertRowIndexToModel(row);
                final PluginMarketStatus st = statusLookup.apply(modelRow);
                c.setForeground(statusForeground.apply(st != null ? st.type() : null, tbl));
            }
            return c;
        }
    }

    /**
     * Heart glyph drawn with Java2D so the like affordance does not depend on the platform font
     * carrying a heart character: filled for a saved like, stroked for an outline.
     */
    public static final class HeartIcon implements Icon {

        private static final Path2D.Double SHAPE = heartShape();

        private final int size;
        private final boolean filled;

        /**
         * Creates a vector heart icon.
         *
         * @param size icon width and height in pixels
         * @param filled {@code true} for a filled heart, {@code false} for an outline
         */
        public HeartIcon(final int size, final boolean filled) {
            this.size = size;
            this.filled = filled;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                g2.scale(size, size);
                g2.setColor(color(component));
                if (filled) {
                    g2.fill(SHAPE);
                } else {
                    g2.setStroke(new BasicStroke(1.6f / size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(SHAPE);
                }
            } finally {
                g2.dispose();
            }
        }

        private static Color color(final Component component) {
            if (component == null) {
                return Color.GRAY;
            }
            if (component.isEnabled()) {
                return component.getForeground();
            }
            final Color disabled = UIManager.getColor("Button.disabledText");
            return disabled != null ? disabled : component.getForeground();
        }

        private static Path2D.Double heartShape() {
            final Path2D.Double path = new Path2D.Double();
            path.moveTo(0.50, 0.93);
            path.curveTo(0.08, 0.66, 0.00, 0.42, 0.14, 0.24);
            path.curveTo(0.27, 0.06, 0.44, 0.10, 0.50, 0.26);
            path.curveTo(0.56, 0.10, 0.73, 0.06, 0.86, 0.24);
            path.curveTo(1.00, 0.42, 0.92, 0.66, 0.50, 0.93);
            path.closePath();
            return path;
        }
    }
}
