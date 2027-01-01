package dev.turboism.adapter.cubism.guide;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.AbstractCellEditor;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableModel;

/**
 * Adds an editable absolute-angle column to the native Guide Settings table.
 *
 * <p>The native table model stays authoritative for every existing column. An outer model adds
 * one trailing column that reads the shared runtime guide angle and writes edits through the
 * modeling-guide bridge, so Cubism keeps its own guide rows, selection and undo behavior.</p>
 */
public final class GuideSettingsAngleColumn {

    private static final String TABLE_FIELD = hostSymbol("modelingGuide.settingsTableField");
    private static final String LISTENER_FIELD = hostSymbol("modelingGuide.settingsListenerField");
    private static final int TYPE_COLUMN = 1;
    private static final int ANGLE_WIDTH = 72;
    private static final int ANGLE_MIN_WIDTH = 48;
    private static final int ANGLE_MAX_WIDTH = 120;
    private static final float DEFAULT_ANGLE = 0.0f;
    private static final float VERTICAL_ANGLE = 90.0f;
    private static final String ANGLE_FORMAT = "%.1f";
    private static final String VERTICAL_TYPE = "VERTICAL";
    private static final String LANGUAGE_CHINESE = "zh";
    private static final String LANGUAGE_JAPANESE = "ja";
    private static final String LANGUAGE_KOREAN = "ko";
    private static final String ANGLE_EDITOR_KEY = "turboism.guide.angleEditor";
    private static final String TABLE_DRAG_KEY = "turboism.guide.angleTableDrag";
    private static final int DRAG_THRESHOLD_PIXELS = 3;
    private static final float DEGREES_PER_PIXEL = 0.5f;

    private GuideSettingsAngleColumn() {}

    /**
     * Wraps one freshly rebuilt native guide-settings table with the angle column.
     *
     * @param panel the native guide-settings panel whose table was rebuilt
     */
    public static void decorate(final Object panel) {
        if (panel == null) {
            return;
        }
        try {
            final JTable table = (JTable) field(panel.getClass(), TABLE_FIELD).get(panel);
            if (table == null) {
                return;
            }
            final TableModel current = table.getModel();
            if (current == null || current instanceof AngleTableModel || current.getColumnCount() < 2) {
                return;
            }
            final TableModelListener nativeListener = listener(panel);
            final int guidColumn = current.getColumnCount() - 1;
            final int angleModelColumn = current.getColumnCount();
            final Map<Integer, ColumnStyle> styles = captureStyles(table);
            final AngleTableModel wrapper = new AngleTableModel(current, nativeListener, angleLabel(table.getLocale()));
            table.setModel(wrapper);
            restoreStyles(table.getColumnModel(), styles);
            removeModelColumn(table.getColumnModel(), guidColumn);
            final int angleViewColumn = viewColumn(table.getColumnModel(), angleModelColumn);
            if (angleViewColumn >= 0) {
                configureAngleColumn(table, angleViewColumn);
            }
            table.revalidate();
            table.repaint();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Leave the native table unchanged when the reviewed panel shape is unavailable.
        }
    }

    private static TableModelListener listener(final Object panel) throws ReflectiveOperationException {
        final Object value = field(panel.getClass(), LISTENER_FIELD).get(panel);
        return value instanceof TableModelListener listener ? listener : null;
    }

    private static Field field(final Class<?> owner, final String name) throws ReflectiveOperationException {
        final Field field = HostHandleBinder.declaredField(owner, name);
        HostHandleBinder.open(field);
        return field;
    }

    private static Map<Integer, ColumnStyle> captureStyles(final JTable table) {
        final TableColumnModel columnModel = table.getColumnModel();
        final Map<Integer, ColumnStyle> styles = new HashMap<>();
        for (int index = 0; index < columnModel.getColumnCount(); index++) {
            final TableColumn column = columnModel.getColumn(index);
            styles.put(
                    column.getModelIndex(),
                    new ColumnStyle(column.getCellRenderer(), column.getCellEditor(), column.getPreferredWidth()));
        }
        return styles;
    }

    private static void restoreStyles(final TableColumnModel columnModel, final Map<Integer, ColumnStyle> styles) {
        for (int index = 0; index < columnModel.getColumnCount(); index++) {
            final TableColumn column = columnModel.getColumn(index);
            final ColumnStyle style = styles.get(column.getModelIndex());
            if (style == null) {
                continue;
            }
            if (style.renderer() != null) {
                column.setCellRenderer(style.renderer());
            }
            if (style.editor() != null) {
                column.setCellEditor(style.editor());
            }
            column.setPreferredWidth(style.preferredWidth());
        }
    }

    private static int viewColumn(final TableColumnModel columnModel, final int modelColumn) {
        for (int index = 0; index < columnModel.getColumnCount(); index++) {
            if (columnModel.getColumn(index).getModelIndex() == modelColumn) {
                return index;
            }
        }
        return -1;
    }

    private static void removeModelColumn(final TableColumnModel columnModel, final int modelColumn) {
        final int viewIndex = viewColumn(columnModel, modelColumn);
        if (viewIndex >= 0) {
            columnModel.removeColumn(columnModel.getColumn(viewIndex));
        }
    }

    private static void configureAngleColumn(final JTable table, final int viewColumn) {
        final TableColumn column = table.getColumnModel().getColumn(viewColumn);
        column.setPreferredWidth(ANGLE_WIDTH);
        column.setMinWidth(ANGLE_MIN_WIDTH);
        column.setMaxWidth(ANGLE_MAX_WIDTH);
        final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
        column.setCellRenderer(renderer);
        column.setCellEditor(new AngleDragCellEditor());
        installTableAngleDrag(table);
    }

    private static void installTableAngleDrag(final JTable table) {
        if (Boolean.TRUE.equals(table.getClientProperty(TABLE_DRAG_KEY))) {
            return;
        }
        table.putClientProperty(TABLE_DRAG_KEY, Boolean.TRUE);
        final MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                final int viewColumn = table.columnAtPoint(event.getPoint());
                if (viewColumn < 0 || !isAngleColumn(table, viewColumn)) {
                    if (table.isEditing() && table.getEditorComponent() instanceof JTextField) {
                        table.getCellEditor().stopCellEditing();
                    }
                    return;
                }
                final int row = table.rowAtPoint(event.getPoint());
                if (row < 0) {
                    return;
                }
                if (!(table.isEditing() && table.getEditingRow() == row && table.getEditingColumn() == viewColumn)) {
                    if (!table.editCellAt(row, viewColumn, event)) {
                        return;
                    }
                }
                final Component component = table.getEditorComponent();
                if (component instanceof JTextField field) {
                    field.requestFocusInWindow();
                    if (field.getClientProperty(ANGLE_EDITOR_KEY) instanceof AngleDragCellEditor editor) {
                        editor.beginDrag(event.getXOnScreen(), field.getText());
                    }
                    field.selectAll();
                    event.consume();
                }
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (table.getEditorComponent() instanceof JTextField field
                        && field.getClientProperty(ANGLE_EDITOR_KEY) instanceof AngleDragCellEditor editor
                        && editor.isDragActive()) {
                    editor.dragTo(event.getXOnScreen());
                    event.consume();
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (table.getEditorComponent() instanceof JTextField field
                        && field.getClientProperty(ANGLE_EDITOR_KEY) instanceof AngleDragCellEditor editor
                        && editor.isDragActive()) {
                    editor.endDrag(event.getXOnScreen());
                    event.consume();
                }
            }
        };
        table.addMouseListener(mouse);
        table.addMouseMotionListener(mouse);
    }

    private static boolean isAngleColumn(final JTable table, final int viewColumn) {
        final int modelColumn = table.convertColumnIndexToModel(viewColumn);
        return modelColumn == table.getModel().getColumnCount() - 1;
    }

    private static String angleLabel(final Locale locale) {
        final String language = locale == null ? "" : locale.getLanguage();
        if (LANGUAGE_CHINESE.equals(language) || LANGUAGE_JAPANESE.equals(language)) {
            return "角度 (°)";
        }
        if (LANGUAGE_KOREAN.equals(language)) {
            return "각도 (°)";
        }
        return "Angle (°)";
    }

    private record ColumnStyle(TableCellRenderer renderer, TableCellEditor editor, int preferredWidth) {}

    /** Text angle editor whose value follows a horizontal press-drag gesture. */
    private static final class AngleDragCellEditor extends AbstractCellEditor implements TableCellEditor {

        private final JTextField field = new JTextField();
        private JTable editTable;
        private int editRow = -1;
        private int editColumn = -1;
        private boolean dragActive;
        private boolean dragging;
        private int dragStartX;
        private float dragStartValue;
        private float lastDraggedValue;

        AngleDragCellEditor() {
            field.setHorizontalAlignment(JTextField.RIGHT);
            field.setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            field.putClientProperty(ANGLE_EDITOR_KEY, this);
            field.addActionListener((ActionEvent event) -> stopCellEditing());
            final MouseAdapter fieldMouse = new MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent event) {
                    if (!SwingUtilities.isLeftMouseButton(event)) {
                        return;
                    }
                    field.requestFocusInWindow();
                    beginDrag(event.getXOnScreen(), field.getText());
                }

                @Override
                public void mouseDragged(final MouseEvent event) {
                    if (dragActive) {
                        dragTo(event.getXOnScreen());
                    }
                }

                @Override
                public void mouseReleased(final MouseEvent event) {
                    if (dragActive) {
                        endDrag(event.getXOnScreen());
                    }
                }
            };
            field.addMouseListener(fieldMouse);
            field.addMouseMotionListener(fieldMouse);
        }

        @Override
        public Component getTableCellEditorComponent(
                final JTable table, final Object value, final boolean selected, final int row, final int column) {
            editTable = table;
            editRow = row;
            editColumn = column;
            field.setText(value == null ? "" : value.toString());
            field.selectAll();
            return field;
        }

        @Override
        public Object getCellEditorValue() {
            return field.getText();
        }

        boolean isDragActive() {
            return dragActive;
        }

        void beginDrag(final int screenX, final String currentText) {
            dragActive = true;
            dragging = false;
            dragStartX = screenX;
            final Float parsed = parse(currentText);
            dragStartValue = parsed == null ? DEFAULT_ANGLE : ModelingGuide.normalizeAngleDegrees(parsed);
            lastDraggedValue = dragStartValue;
        }

        void dragTo(final int screenX) {
            if (!dragActive) {
                return;
            }
            final int delta = screenX - dragStartX;
            if (!dragging && Math.abs(delta) < DRAG_THRESHOLD_PIXELS) {
                return;
            }
            dragging = true;
            final float next = ModelingGuide.normalizeAngleDegrees(dragStartValue + delta * DEGREES_PER_PIXEL);
            if (Float.compare(next, lastDraggedValue) == 0) {
                return;
            }
            lastDraggedValue = next;
            final String text = format(next);
            field.setText(text);
            if (editTable != null && editRow >= 0 && editColumn >= 0) {
                editTable.setValueAt(text, editRow, editColumn);
            }
        }

        void endDrag(final int screenX) {
            if (!dragActive) {
                return;
            }
            dragTo(screenX);
            final boolean wasDragging = dragging;
            dragActive = false;
            dragging = false;
            if (wasDragging) {
                if (editTable != null && editRow >= 0 && editColumn >= 0) {
                    editTable.setValueAt(format(lastDraggedValue), editRow, editColumn);
                }
                stopCellEditing();
            }
        }

        private static Float parse(final String text) {
            if (text == null || text.isBlank()) {
                return null;
            }
            try {
                final float value = Float.parseFloat(text.trim().replace(',', '.'));
                return Float.isFinite(value) ? value : null;
            } catch (NumberFormatException invalid) {
                return null;
            }
        }

        private static String format(final float angle) {
            return String.format(Locale.ROOT, ANGLE_FORMAT, angle);
        }
    }

    private static final class AngleTableModel extends AbstractTableModel {

        private final TableModel delegate;
        private final TableModelListener nativeListener;
        private final String angleLabel;
        private final int guidColumn;
        private final int angleColumn;

        AngleTableModel(final TableModel delegate, final TableModelListener nativeListener, final String angleLabel) {
            this.delegate = delegate;
            this.nativeListener = nativeListener;
            this.angleLabel = angleLabel;
            this.guidColumn = delegate.getColumnCount() - 1;
            this.angleColumn = delegate.getColumnCount();
            delegate.addTableModelListener(event -> {
                if (nativeListener != null) {
                    nativeListener.tableChanged(event);
                }
                fireTableChanged(new TableModelEvent(
                        AngleTableModel.this,
                        event.getFirstRow(),
                        event.getLastRow(),
                        event.getColumn(),
                        event.getType()));
            });
        }

        @Override
        public int getRowCount() {
            return delegate.getRowCount();
        }

        @Override
        public int getColumnCount() {
            return delegate.getColumnCount() + 1;
        }

        @Override
        public String getColumnName(final int column) {
            return column == angleColumn ? angleLabel : delegate.getColumnName(column);
        }

        @Override
        public Class<?> getColumnClass(final int column) {
            return column == angleColumn ? String.class : delegate.getColumnClass(column);
        }

        @Override
        public boolean isCellEditable(final int row, final int column) {
            return column == angleColumn || delegate.isCellEditable(row, column);
        }

        @Override
        public Object getValueAt(final int row, final int column) {
            if (column != angleColumn) {
                return delegate.getValueAt(row, column);
            }
            return formatAngle(angleFor(guideIdAt(row), fallbackAngle(row)));
        }

        @Override
        public void setValueAt(final Object value, final int row, final int column) {
            if (column != angleColumn) {
                delegate.setValueAt(value, row, column);
                return;
            }
            final String guideId = guideIdAt(row);
            final Float parsed = parseAngle(value);
            if (guideId != null && parsed != null) {
                NativeModelingGuideBridge.setGuideAngle(
                        GuideId.of(guideId), ModelingGuide.normalizeAngleDegrees(parsed));
            }
            fireTableCellUpdated(row, column);
        }

        private String guideIdAt(final int row) {
            if (row < 0 || row >= getRowCount() || guidColumn < 0) {
                return null;
            }
            return delegate.getValueAt(row, guidColumn) instanceof String value && !value.isBlank() ? value : null;
        }

        private float fallbackAngle(final int row) {
            final Object type = delegate.getValueAt(row, TYPE_COLUMN);
            return type instanceof Enum<?> value && VERTICAL_TYPE.equals(value.name()) ? VERTICAL_ANGLE : DEFAULT_ANGLE;
        }

        private static float angleFor(final String guideId, final float fallback) {
            if (guideId == null) {
                return fallback;
            }
            final List<ModelingGuide> guides = NativeModelingGuideBridge.currentGuides();
            for (final ModelingGuide guide : guides) {
                if (guide.id().value().equals(guideId)) {
                    return guide.angleDegrees();
                }
            }
            return fallback;
        }

        private static Float parseAngle(final Object value) {
            if (value == null) {
                return null;
            }
            if (value instanceof Number number) {
                return Float.isFinite(number.floatValue()) ? number.floatValue() : null;
            }
            final String text = value.toString().trim().replace(',', '.');
            if (text.isEmpty()) {
                return null;
            }
            try {
                final float parsed = Float.parseFloat(text);
                return Float.isFinite(parsed) ? parsed : null;
            } catch (NumberFormatException invalid) {
                return null;
            }
        }

        private static String formatAngle(final float angle) {
            return String.format(Locale.ROOT, ANGLE_FORMAT, angle);
        }
    }
}
