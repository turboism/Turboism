package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.awt.Component;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Table models and cell renderers shared by {@link TextureAtlasStatisticsWindow}.
 */
final class TextureAtlasStatisticsTables {

    static final int COL_STATUS = 0;
    static final int COL_MESH = 1;
    static final int COL_SIZE = 2;
    static final int COL_SCALE = 3;
    static final int COL_DENSITY = 4;

    static final int PAGE_COL_NAME = 0;
    static final int PAGE_COL_RESOLUTION = 1;
    static final int PAGE_COL_ITEMS = 2;
    static final int PAGE_COL_OCCUPANCY = 3;
    static final int PAGE_COL_VRAM = 4;

    private static final double PERCENT_SCALE = 100.0;
    private static final String KEY_STATUS_UNDER = "texture-atlas-stats.status.under";
    private static final String KEY_STATUS_BALANCED = "texture-atlas-stats.status.balanced";
    private static final String KEY_STATUS_OVER = "texture-atlas-stats.status.over";
    private static final String KEY_COL_STATUS = "texture-atlas-stats.window.col.status";
    private static final String KEY_COL_MESH = "texture-atlas-stats.window.col.mesh";
    private static final String KEY_COL_SIZE = "texture-atlas-stats.window.col.size";
    private static final String KEY_COL_SCALE = "texture-atlas-stats.window.col.scale";
    private static final String KEY_COL_DENSITY = "texture-atlas-stats.window.col.density";
    private static final String KEY_COL_PAGE = "texture-atlas-stats.window.col.page";
    private static final String KEY_COL_RESOLUTION = "texture-atlas-stats.window.col.resolution";
    private static final String KEY_COL_ITEMS = "texture-atlas-stats.window.col.items";
    private static final String KEY_COL_OCCUPANCY = "texture-atlas-stats.window.col.occupancy";
    private static final String KEY_COL_VRAM = "texture-atlas-stats.window.col.vram";
    private static final String KEY_PAGE_ACTIVE_FORMAT = "texture-atlas-stats.window.page.active";

    private TextureAtlasStatisticsTables() {}

    static String displayPageName(final TextureAtlasEditorPage page) {
        final String name = page.name();
        return (name == null || name.isBlank()) ? String.valueOf(page.pageIndex()) : name;
    }

    static DefaultTableCellRenderer rightAlignedRenderer() {
        final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.setHorizontalAlignment(SwingConstants.RIGHT);
        return renderer;
    }

    static final class DensityTableModel extends AbstractTableModel {
        private final String[] columns;
        private List<ArtMeshTexelDensity> rows = List.of();

        DensityTableModel(final PluginLocalization i18n) {
            this.columns = new String[] {
                i18n.text(KEY_COL_STATUS),
                i18n.text(KEY_COL_MESH),
                i18n.text(KEY_COL_SIZE),
                i18n.text(KEY_COL_SCALE),
                i18n.text(KEY_COL_DENSITY)
            };
        }

        void setEntries(final List<ArtMeshTexelDensity> next) {
            rows = List.copyOf(next);
            fireTableDataChanged();
        }

        ArtMeshTexelDensity entryAt(final int modelRow) {
            return (modelRow >= 0 && modelRow < rows.size()) ? rows.get(modelRow) : null;
        }

        int indexOfArtMeshId(final String artMeshId) {
            if (artMeshId == null || artMeshId.isEmpty()) {
                return -1;
            }
            for (int i = 0; i < rows.size(); i++) {
                if (artMeshId.equals(rows.get(i).artMeshId())) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return switch (columnIndex) {
                case COL_STATUS -> TexelDensityStatus.class;
                case COL_SCALE, COL_DENSITY -> Double.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final ArtMeshTexelDensity entry = rows.get(rowIndex);
            return switch (columnIndex) {
                case COL_STATUS -> entry.status();
                case COL_MESH -> entry.artMeshName();
                case COL_SIZE -> entry.textureWidth() + " x " + entry.textureHeight();
                case COL_SCALE -> entry.atlasScale();
                case COL_DENSITY -> entry.effectiveTexelsPerCanvasUnit();
                default -> "";
            };
        }
    }

    static final class PagesTableModel extends AbstractTableModel {
        private final PluginLocalization i18n;
        private final String[] columns;
        private List<TextureAtlasEditorPage> rows = List.of();
        private int activeIndex = -1;

        PagesTableModel(final PluginLocalization i18n) {
            this.i18n = i18n;
            this.columns = new String[] {
                i18n.text(KEY_COL_PAGE),
                i18n.text(KEY_COL_RESOLUTION),
                i18n.text(KEY_COL_ITEMS),
                i18n.text(KEY_COL_OCCUPANCY),
                i18n.text(KEY_COL_VRAM)
            };
        }

        void setPages(final List<TextureAtlasEditorPage> next, final Optional<TextureAtlasEditorPage> activePage) {
            rows = List.copyOf(next);
            activeIndex = activePage.map(TextureAtlasEditorPage::pageIndex).orElse(-1);
            fireTableDataChanged();
        }

        TextureAtlasEditorPage pageAt(final int modelRow) {
            return (modelRow >= 0 && modelRow < rows.size()) ? rows.get(modelRow) : null;
        }

        int indexOfPageIndex(final int pageIndex) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).pageIndex() == pageIndex) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return switch (columnIndex) {
                case PAGE_COL_ITEMS -> Integer.class;
                case PAGE_COL_OCCUPANCY, PAGE_COL_VRAM -> Double.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final TextureAtlasEditorPage page = rows.get(rowIndex);
            return switch (columnIndex) {
                case PAGE_COL_NAME -> {
                    final String name = displayPageName(page);
                    yield page.pageIndex() == activeIndex ? i18n.format(KEY_PAGE_ACTIVE_FORMAT, name) : name;
                }
                case PAGE_COL_RESOLUTION -> page.width() + " x " + page.height();
                case PAGE_COL_ITEMS -> page.items().size();
                case PAGE_COL_OCCUPANCY -> page.occupancyRatio() * PERCENT_SCALE;
                case PAGE_COL_VRAM -> page.estimatedRgbaVramMegabytes();
                default -> "";
            };
        }
    }

    static final class StatusCellRenderer extends DefaultTableCellRenderer {
        private final PluginLocalization i18n;

        StatusCellRenderer(final PluginLocalization i18n) {
            this.i18n = i18n;
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value instanceof TexelDensityStatus status) {
                setText(statusLabel(status, i18n));
                if (!isSelected) {
                    setForeground(statusColor(status));
                }
            }
            return this;
        }

        private static String statusLabel(final TexelDensityStatus status, final PluginLocalization i18n) {
            return switch (status) {
                case UNDER_SAMPLED -> i18n.text(KEY_STATUS_UNDER);
                case BALANCED -> i18n.text(KEY_STATUS_BALANCED);
                case OVER_SAMPLED -> i18n.text(KEY_STATUS_OVER);
            };
        }

        private static Color statusColor(final TexelDensityStatus status) {
            return switch (status) {
                case UNDER_SAMPLED -> TurboismThemeTokens.warningForeground();
                case BALANCED -> TurboismThemeTokens.successForeground();
                case OVER_SAMPLED -> TurboismThemeTokens.errorForeground();
            };
        }
    }

    static final class FormattedDoubleRenderer extends DefaultTableCellRenderer {
        private final String format;
        private final String suffix;

        FormattedDoubleRenderer(final String format, final String suffix) {
            this.format = format;
            this.suffix = suffix;
            setHorizontalAlignment(SwingConstants.RIGHT);
        }

        @Override
        protected void setValue(final Object value) {
            if (value instanceof Number number) {
                setText(String.format(Locale.ROOT, format, number.doubleValue()) + suffix);
            } else {
                super.setValue(value);
            }
        }
    }
}
