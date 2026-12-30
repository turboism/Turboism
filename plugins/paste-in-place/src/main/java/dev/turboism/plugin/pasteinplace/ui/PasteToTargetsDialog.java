package dev.turboism.plugin.pasteinplace.ui;

import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;

/**
 * Modal dialog for mapping selected objects to target parent Parts or Deformers, copy names, and
 * copy IDs before executing paste.
 */
public final class PasteToTargetsDialog extends JDialog {

    private static final int DIALOG_WIDTH = 920;
    private static final int DIALOG_HEIGHT = 460;
    private static final int ROW_HEIGHT = 44;
    private static final int THUMBNAIL_SIZE = 36;
    private static final int NATIVE_THUMBNAIL_ICON_SIZE = 24;
    private static final int SMALL_ICON_SIZE = 16;
    private static final int THUMBNAIL_PADDING = 2;
    private static final int THUMBNAIL_COLUMN_WIDTH = 52;
    private static final int NAME_COLUMN_WIDTH = 150;
    private static final int ID_COLUMN_WIDTH = 150;
    private static final int TARGET_COLUMN_WIDTH = 230;
    private static final int CUSTOM_NAME_COLUMN_WIDTH = 160;
    private static final int CUSTOM_ID_COLUMN_WIDTH = 160;
    private static final int UV_BOUND_PADDING_PX = 2;

    private static final int COL_THUMBNAIL = 0;
    private static final int COL_SOURCE_NAME = 1;
    private static final int COL_SOURCE_ID = 2;
    private static final int COL_TARGET_PARENT = 3;
    private static final int COL_CUSTOM_NAME = 4;
    private static final int COL_CUSTOM_ID = 5;

    /**
     * Initial row data supplied by the service before opening the dialog.
     *
     * @param sourceId source object identifier
     * @param sourceName source object display name
     * @param kind source object kind
     * @param thumbnail optional thumbnail icon
     * @param sourceParent original parent target option
     * @param initialTargetParent initially suggested target parent option
     * @param initialCopyName initial copy display name
     * @param initialCopyId initial copy identifier
     */
    public record InitialRow(
            String sourceId,
            String sourceName,
            EditObjectKind kind,
            Icon thumbnail,
            TargetMatcher.TargetOption sourceParent,
            TargetMatcher.TargetOption initialTargetParent,
            String initialCopyName,
            String initialCopyId) {
        /**
         * Validates initial row fields.
         *
         * @param sourceId source object identifier
         * @param sourceName source object display name
         * @param kind source object kind
         * @param thumbnail optional thumbnail icon
         * @param sourceParent original parent target option
         * @param initialTargetParent initially suggested target parent option
         * @param initialCopyName initial copy display name
         * @param initialCopyId initial copy identifier
         */
        public InitialRow {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(sourceName, "sourceName");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(sourceParent, "sourceParent");
            Objects.requireNonNull(initialTargetParent, "initialTargetParent");
            Objects.requireNonNull(initialCopyName, "initialCopyName");
            Objects.requireNonNull(initialCopyId, "initialCopyId");
        }
    }

    /**
     * Confirmed per-row paste instructions returned when the user clicks Paste.
     *
     * @param sourceId source object identifier
     * @param targetParentId confirmed destination parent identifier
     * @param targetKind destination parent kind
     * @param customName confirmed copy display name
     * @param customId confirmed copy identifier
     */
    public record ConfirmedRow(
            String sourceId, String targetParentId, EditObjectKind targetKind, String customName, String customId) {
        /**
         * Validates and normalizes confirmed row fields.
         *
         * @param sourceId source object identifier
         * @param targetParentId confirmed destination parent identifier
         * @param targetKind destination parent kind
         * @param customName confirmed copy display name
         * @param customId confirmed copy identifier
         */
        public ConfirmedRow {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(targetParentId, "targetParentId");
            Objects.requireNonNull(targetKind, "targetKind");
            customName = customName == null ? "" : customName.trim();
            customId = customId == null ? "" : customId.trim();
        }
    }

    private static final class MutableRow {
        final InitialRow initial;
        TargetMatcher.TargetOption targetParent;
        String customName;
        String customId;
        boolean manuallyEditedTarget;

        MutableRow(final InitialRow initial) {
            this.initial = initial;
            this.targetParent = initial.initialTargetParent();
            this.customName = initial.initialCopyName();
            this.customId = initial.initialCopyId();
        }
    }

    private final transient PluginLocalization i18n;
    private final transient UiResourceService uiResources;
    private final transient Map<EditObjectKind, Icon> smallKindIcons = new EnumMap<>(EditObjectKind.class);
    private final transient List<TargetMatcher.TargetOption> targetOptions;
    private final transient List<MutableRow> rows;
    private final transient TargetTableModel tableModel;
    private final transient JTable table;
    private transient boolean updatingRows;
    private transient List<ConfirmedRow> confirmedResult;

    /**
     * Builds initial rows with thumbnails, shows the modal dialog, and maps confirmed rows back to service DTOs.
     *
     * @param model active Cubism model
     * @param i18n localization bundle
     * @param uiResources host UI resource service
     * @param candidates candidate rows to display
     * @param allOptions all selectable target parent options
     * @return confirmed target mappings, or an empty list when canceled
     */
    public static List<dev.turboism.plugin.pasteinplace.model.TargetDialogPrompt.ConfirmedTarget> prompt(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final PluginLocalization i18n,
            final UiResourceService uiResources,
            final List<dev.turboism.plugin.pasteinplace.model.TargetDialogPrompt.TargetCandidate> candidates,
            final List<TargetMatcher.TargetOption> allOptions) {
        final List<InitialRow> initialRows = new ArrayList<>(candidates.size());
        for (final var candidate : candidates) {
            final Icon icon = loadThumbnail(model, uiResources, candidate.sourceId(), candidate.kind());
            initialRows.add(new InitialRow(
                    candidate.sourceId(),
                    candidate.sourceName(),
                    candidate.kind(),
                    icon,
                    candidate.sourceParent(),
                    candidate.initialTargetParent(),
                    candidate.initialCopyName(),
                    candidate.initialCopyId()));
        }
        final List<ConfirmedRow> confirmed =
                new PasteToTargetsDialog(i18n, uiResources, initialRows, allOptions).showDialog();
        if (confirmed == null || confirmed.isEmpty()) {
            return List.of();
        }
        return confirmed.stream()
                .map(row -> new dev.turboism.plugin.pasteinplace.model.TargetDialogPrompt.ConfirmedTarget(
                        row.sourceId(), row.targetParentId(), row.targetKind(), row.customName(), row.customId()))
                .toList();
    }

    private static Icon loadThumbnail(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final UiResourceService uiResources,
            final String sourceId,
            final EditObjectKind kind) {
        if (kind == EditObjectKind.ART_MESH) {
            try {
                final dev.turboism.sdk.cubism.model.Drawable drawable =
                        model.drawables().find(new dev.turboism.sdk.cubism.id.ArtMeshId(sourceId));
                final Optional<TexturePixels> fullPixels = drawable.texturePixels();
                if (fullPixels.isPresent()) {
                    try {
                        return renderMeshThumbnail(fullPixels.get(), drawable.geometry());
                    } catch (final RuntimeException ignored) {
                        // Fall through to textureThumbnail when authoring geometry is unavailable.
                    }
                }
                final Optional<Icon> thumb = drawable.textureThumbnail().map(PasteToTargetsDialog::thumbnailIcon);
                if (thumb.isPresent()) {
                    return thumb.get();
                }
            } catch (final RuntimeException ignored) {
                // Fall through to native Cubism icon.
            }
        }
        return nativeThumbnailIcon(uiResources, kind).orElse(null);
    }

    /**
     * Creates the modal Paste to Targets dialog.
     *
     * @param i18n localization bundle
     * @param uiResources host UI resource service
     * @param initialRows initial rows to display
     * @param targetOptions selectable target parent options
     */
    public PasteToTargetsDialog(
            final PluginLocalization i18n,
            final UiResourceService uiResources,
            final List<InitialRow> initialRows,
            final List<TargetMatcher.TargetOption> targetOptions) {
        super(TurboismWindowFactory.editorOwner(), i18n.text("dialog.title"), ModalityType.APPLICATION_MODAL);
        TurboismWindowFactory.style(this);
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.uiResources = Objects.requireNonNull(uiResources, "uiResources");
        this.targetOptions = List.copyOf(Objects.requireNonNull(targetOptions, "targetOptions"));
        this.rows = new ArrayList<>(initialRows.size());
        for (final InitialRow row : initialRows) {
            this.rows.add(new MutableRow(row));
        }
        this.tableModel = new TargetTableModel();
        this.table = buildTable();

        final JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(new JScrollPane(table), BorderLayout.CENTER);
        root.add(buildActions(), BorderLayout.SOUTH);

        setContentPane(root);
        setPreferredSize(new Dimension(DIALOG_WIDTH, DIALOG_HEIGHT));
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(getOwner());
    }

    /**
     * Shows the modal dialog and returns confirmed rows, or {@code null} when cancelled.
     *
     * @return confirmed rows, or {@code null} when cancelled
     */
    public List<ConfirmedRow> showDialog() {
        setVisible(true);
        return confirmedResult;
    }

    /**
     * Renders a sharp, aspect-preserving thumbnail by cropping {@code pixels} to {@code geometry}'s
     * UV bounding box and downscaling progressively with bicubic filtering.
     *
     * @param pixels source texture pixels
     * @param geometry ArtMesh UV geometry
     * @return rendered thumbnail icon
     */
    public static Icon renderMeshThumbnail(final TexturePixels pixels, final ArtMeshGeometry geometry) {
        final List<Point2> uvs = geometry.uvs();
        if (uvs.isEmpty()) {
            return thumbnailIcon(pixels);
        }
        final int width = pixels.width();
        final int height = pixels.height();
        final double[] out = new double[2];
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (final Point2 uv : uvs) {
            pixels.uvToPixel(uv.x(), uv.y(), out);
            minX = Math.min(minX, out[0]);
            minY = Math.min(minY, out[1]);
            maxX = Math.max(maxX, out[0]);
            maxY = Math.max(maxY, out[1]);
        }
        final int x0 = Math.max(0, (int) Math.floor(minX) - UV_BOUND_PADDING_PX);
        final int y0 = Math.max(0, (int) Math.floor(minY) - UV_BOUND_PADDING_PX);
        final int x1 = Math.min(width, (int) Math.ceil(maxX) + UV_BOUND_PADDING_PX);
        final int y1 = Math.min(height, (int) Math.ceil(maxY) + UV_BOUND_PADDING_PX);
        final int cropW = x1 - x0;
        final int cropH = y1 - y0;
        if (cropW < 1 || cropH < 1) {
            return thumbnailIcon(pixels);
        }
        final BufferedImage crop = new BufferedImage(cropW, cropH, BufferedImage.TYPE_INT_ARGB);
        crop.setRGB(0, 0, cropW, cropH, pixels.argb(), y0 * width + x0, width);
        return fitIntoThumbnail(crop);
    }

    /**
     * Converts a Cubism {@code TexturePixels} thumbnail to a crisp aspect-preserving icon.
     *
     * @param pixels source texture pixels
     * @return scaled thumbnail icon
     */
    public static Icon thumbnailIcon(final TexturePixels pixels) {
        final BufferedImage raw = new BufferedImage(pixels.width(), pixels.height(), BufferedImage.TYPE_INT_ARGB);
        raw.setRGB(0, 0, pixels.width(), pixels.height(), pixels.argb(), 0, pixels.width());
        return fitIntoThumbnail(raw);
    }

    /**
     * Resolves Cubism's native icon for {@code kind} through {@link UiResourceService}.
     *
     * @param uiResources host UI resource service
     * @param kind object kind
     * @return resolved native thumbnail icon, or empty if unavailable
     */
    public static Optional<Icon> nativeThumbnailIcon(final UiResourceService uiResources, final EditObjectKind kind) {
        return nativeObjectIcon(uiResources, kind, NATIVE_THUMBNAIL_ICON_SIZE);
    }

    /**
     * Resolves Cubism's native icon for {@code kind} scaled cleanly to {@code size} pixels.
     *
     * @param uiResources host UI resource service
     * @param kind object kind
     * @param size target icon edge size in pixels
     * @return resolved native icon, or empty if unavailable
     */
    public static Optional<Icon> nativeObjectIcon(
            final UiResourceService uiResources, final EditObjectKind kind, final int size) {
        final CubismIcon key = cubismIconFor(kind);
        if (key == null) {
            return Optional.empty();
        }
        return uiResources.iconImage(new UiIconRef(key)).map(raster -> rasterToIcon(raster, size));
    }

    private static CubismIcon cubismIconFor(final EditObjectKind kind) {
        return switch (kind) {
            case WARP_DEFORMER -> CubismIcon.WARP_DEFORMER;
            case ROTATION_DEFORMER -> CubismIcon.ROTATION_DEFORMER;
            case PART -> CubismIcon.PART;
            case ART_MESH -> CubismIcon.ART_MESH;
            case ART_PATH, GLUE -> null;
        };
    }

    private static Icon rasterToIcon(final UiRasterImage raster, final int size) {
        final BufferedImage raw = new BufferedImage(raster.width(), raster.height(), BufferedImage.TYPE_INT_ARGB);
        raw.setRGB(0, 0, raster.width(), raster.height(), raster.argb(), 0, raster.width());
        if (raster.width() == size && raster.height() == size) {
            return new ImageIcon(raw);
        }
        final BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(raw, 0, 0, size, size, null);
        } finally {
            g.dispose();
        }
        return new ImageIcon(scaled);
    }

    private static Icon fitIntoThumbnail(final BufferedImage source) {
        final int maxContent = THUMBNAIL_SIZE - THUMBNAIL_PADDING * 2;
        final double scale =
                Math.min((double) maxContent / source.getWidth(), (double) maxContent / source.getHeight());
        final int targetW = Math.max(1, (int) Math.round(source.getWidth() * scale));
        final int targetH = Math.max(1, (int) Math.round(source.getHeight() * scale));
        final BufferedImage scaled = progressiveDownscale(source, targetW, targetH);

        final BufferedImage canvas = new BufferedImage(THUMBNAIL_SIZE, THUMBNAIL_SIZE, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final int dx = (THUMBNAIL_SIZE - targetW) / 2;
            final int dy = (THUMBNAIL_SIZE - targetH) / 2;
            g.drawImage(scaled, dx, dy, targetW, targetH, null);
        } finally {
            g.dispose();
        }
        return new ImageIcon(canvas);
    }

    private static BufferedImage progressiveDownscale(
            final BufferedImage source, final int targetW, final int targetH) {
        BufferedImage current = source;
        int w = source.getWidth();
        int h = source.getHeight();
        while (w / 2 > targetW && h / 2 > targetH) {
            w = Math.max(targetW, w / 2);
            h = Math.max(targetH, h / 2);
            final BufferedImage step = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = step.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(current, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            current = step;
        }
        return current;
    }

    private Icon smallIconFor(final EditObjectKind kind) {
        return smallKindIcons.computeIfAbsent(
                kind, k -> nativeObjectIcon(uiResources, k, SMALL_ICON_SIZE).orElse(null));
    }

    private JTable buildTable() {
        final JTable grid = new JTable(tableModel);
        grid.setRowHeight(ROW_HEIGHT);
        grid.setFillsViewportHeight(true);
        grid.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        final TableColumnModel columns = grid.getColumnModel();
        columns.getColumn(COL_THUMBNAIL).setPreferredWidth(THUMBNAIL_COLUMN_WIDTH);
        columns.getColumn(COL_THUMBNAIL).setMaxWidth(THUMBNAIL_COLUMN_WIDTH + 8);
        columns.getColumn(COL_SOURCE_NAME).setPreferredWidth(NAME_COLUMN_WIDTH);
        columns.getColumn(COL_SOURCE_ID).setPreferredWidth(ID_COLUMN_WIDTH);
        columns.getColumn(COL_TARGET_PARENT).setPreferredWidth(TARGET_COLUMN_WIDTH);
        columns.getColumn(COL_CUSTOM_NAME).setPreferredWidth(CUSTOM_NAME_COLUMN_WIDTH);
        columns.getColumn(COL_CUSTOM_ID).setPreferredWidth(CUSTOM_ID_COLUMN_WIDTH);

        final DefaultTableCellRenderer iconRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    final JTable t,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                super.getTableCellRendererComponent(t, "", isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.CENTER);
                setIcon(value instanceof Icon icon ? icon : null);
                return this;
            }
        };
        columns.getColumn(COL_THUMBNAIL).setCellRenderer(iconRenderer);

        final JComboBox<TargetMatcher.TargetOption> targetCombo =
                new JComboBox<>(targetOptions.toArray(TargetMatcher.TargetOption[]::new));
        targetCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof TargetMatcher.TargetOption option) {
                    setText(option.displayPath());
                    setIcon(smallIconFor(option.kind()));
                }
                return this;
            }
        });
        columns.getColumn(COL_TARGET_PARENT).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    final JTable t,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                if (value instanceof TargetMatcher.TargetOption option) {
                    setText(option.displayPath());
                    setIcon(smallIconFor(option.kind()));
                } else {
                    setIcon(null);
                }
                return this;
            }
        });
        columns.getColumn(COL_TARGET_PARENT).setCellEditor(new DefaultCellEditor(targetCombo) {
            @Override
            public Component getTableCellEditorComponent(
                    final JTable t, final Object value, final boolean isSelected, final int row, final int column) {
                final MutableRow mutable = rows.get(row);
                targetCombo.removeAllItems();
                for (final TargetMatcher.TargetOption option : targetOptions) {
                    if (mutable.initial.kind() == EditObjectKind.PART && option.isDeformer()) {
                        continue;
                    }
                    if (option.targetId().equals(mutable.initial.sourceId())) {
                        continue;
                    }
                    targetCombo.addItem(option);
                }
                targetCombo.setSelectedItem(value);
                return targetCombo;
            }
        });
        return grid;
    }

    private JPanel buildActions() {
        final JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        final JButton cancel = new JButton(i18n.text("dialog.cancel"));
        cancel.addActionListener(ignored -> {
            confirmedResult = null;
            dispose();
        });
        final JButton confirm = new JButton(i18n.text("dialog.confirm"));
        confirm.addActionListener(ignored -> onConfirm());
        panel.add(cancel);
        panel.add(confirm);
        getRootPane().setDefaultButton(confirm);
        return panel;
    }

    private void propagateSimilarTargetChange(final int editedIndex, final TargetMatcher.TargetOption newTarget) {
        if (updatingRows) {
            return;
        }
        final MutableRow edited = rows.get(editedIndex);
        if (newTarget.partId().equals(edited.initial.sourceParent().partId())) {
            return;
        }
        updatingRows = true;
        try {
            for (int index = 0; index < rows.size(); index++) {
                if (index == editedIndex) {
                    continue;
                }
                final MutableRow other = rows.get(index);
                if (other.manuallyEditedTarget) {
                    continue;
                }
                final Optional<TargetMatcher.TargetOption> inferred = TargetMatcher.inferSimilarParent(
                        edited.initial.sourceParent(), newTarget, other.initial.sourceParent(), targetOptions);
                if (inferred.isPresent()) {
                    other.targetParent = inferred.get();
                    tableModel.fireTableRowsUpdated(index, index);
                }
            }
        } finally {
            updatingRows = false;
        }
    }

    private void onConfirm() {
        stopEditing();
        final List<ConfirmedRow> result = new ArrayList<>(rows.size());
        for (final MutableRow row : rows) {
            result.add(new ConfirmedRow(
                    row.initial.sourceId(),
                    row.targetParent.targetId(),
                    row.targetParent.kind(),
                    row.customName,
                    row.customId));
        }
        confirmedResult = List.copyOf(result);
        dispose();
    }

    private void stopEditing() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    private final class TargetTableModel extends AbstractTableModel {

        private final String[] headers = {
            i18n.text("dialog.col.thumbnail"),
            i18n.text("dialog.col.name"),
            i18n.text("dialog.col.id"),
            i18n.text("dialog.col.target"),
            i18n.text("dialog.col.customName"),
            i18n.text("dialog.col.customId")
        };

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return headers.length;
        }

        @Override
        public String getColumnName(final int column) {
            return headers[column];
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == COL_TARGET_PARENT || columnIndex == COL_CUSTOM_NAME || columnIndex == COL_CUSTOM_ID;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final MutableRow row = rows.get(rowIndex);
            return switch (columnIndex) {
                case COL_THUMBNAIL -> row.initial.thumbnail();
                case COL_SOURCE_NAME -> row.initial.sourceName();
                case COL_SOURCE_ID -> row.initial.sourceId();
                case COL_TARGET_PARENT -> row.targetParent;
                case COL_CUSTOM_NAME -> row.customName;
                case COL_CUSTOM_ID -> row.customId;
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object value, final int rowIndex, final int columnIndex) {
            final MutableRow row = rows.get(rowIndex);
            if (columnIndex == COL_TARGET_PARENT && value instanceof TargetMatcher.TargetOption option) {
                row.targetParent = option;
                row.manuallyEditedTarget = true;
                fireTableCellUpdated(rowIndex, columnIndex);
                propagateSimilarTargetChange(rowIndex, option);
            } else if (columnIndex == COL_CUSTOM_NAME) {
                row.customName = value == null ? "" : value.toString().trim();
                fireTableCellUpdated(rowIndex, columnIndex);
            } else if (columnIndex == COL_CUSTOM_ID) {
                row.customId = value == null ? "" : value.toString().trim();
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }
}
