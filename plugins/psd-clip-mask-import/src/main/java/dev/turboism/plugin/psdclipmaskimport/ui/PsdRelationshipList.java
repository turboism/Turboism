package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlan;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.*;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.*;

/** A single renderer serves all rows. Only visible cells can request icons. */
public final class PsdRelationshipList extends JList<PsdRelationshipRows.Row> {
    private static final int ICON_SIZE = 32, ROW_INSET = 4, ROW_HEIGHT = ICON_SIZE + 2 * ROW_INSET;
    private static final int MIN_ROW_WIDTH = 640, GAP = 6, INDENT = 30, PADDING = 184;
    private static final String TOGGLE = "toggle-relationship", SPACE = " ", ARROW = "→";
    private final transient PluginLocalization i18n;
    private final transient Set<PsdClipMaskPlan.SourceRef> excluded;
    private final transient Runnable changed;
    private transient Map<PsdClipMaskPlan.SourceRef, Set<String>> notes = Map.of();

    /**
     * Creates a relationship list component.
     *
     * @param rows relationship rows to display
     * @param i18n localization bundle
     * @param excluded mutable set of excluded source references
     * @param changed callback invoked when row inclusion toggles
     * @param thumbnails lazy thumbnail loader
     */
    public PsdRelationshipList(
            List<PsdRelationshipRows.Row> rows,
            PluginLocalization i18n,
            Set<PsdClipMaskPlan.SourceRef> excluded,
            Runnable changed,
            PsdThumbnails thumbnails) {
        super(rows.toArray(PsdRelationshipRows.Row[]::new));
        this.i18n = i18n;
        this.excluded = excluded;
        this.changed = changed;
        setOpaque(false);
        setFixedCellHeight(ROW_HEIGHT);
        setFixedCellWidth(MIN_ROW_WIDTH);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setCellRenderer(new Cell(thumbnails));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) return;
                int index = locationToIndex(event.getPoint());
                if (index >= 0 && getCellBounds(index, index).contains(event.getPoint())) toggle(index);
            }
        });
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), TOGGLE);
        getActionMap().put(TOGGLE, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (getSelectedIndex() >= 0) toggle(getSelectedIndex());
            }
        });
    }

    private void toggle(int index) {
        var ref = getModel().getElementAt(index).ref();
        if (!excluded.add(ref)) excluded.remove(ref);
        changed.run();
    }

    /**
     * Updates conflict and skip notes displayed alongside each row.
     *
     * @param notes map of source references to localized note strings
     */
    public void updateNotes(Map<PsdClipMaskPlan.SourceRef, Set<String>> notes) {
        this.notes = notes;
        if (!isVisible()) return;
        var metrics = getFontMetrics(getFont());
        int width = MIN_ROW_WIDTH;
        for (int i = 0; i < getModel().getSize(); i++) {
            var row = getModel().getElementAt(i);
            width = Math.max(width, PADDING + metrics.stringWidth(row.display(notes, i18n)));
        }
        setFixedCellWidth(width);
        repaint();
    }

    private final class Cell extends JPanel implements ListCellRenderer<PsdRelationshipRows.Row> {
        private final JCheckBox check = new JCheckBox();
        private final JLabel targetIcon = new JLabel(), baseIcon = new JLabel();
        private final JLabel target = new JLabel(), base = new JLabel(), arrow = new JLabel(ARROW);
        private final PsdThumbnails thumbnails;

        Cell(PsdThumbnails thumbnails) {
            super(new FlowLayout(FlowLayout.LEADING, GAP, ROW_INSET));
            this.thumbnails = thumbnails;
            setBorder(BorderFactory.createEmptyBorder(0, INDENT, 0, 0));
            check.setOpaque(false);
            for (var icon : List.of(targetIcon, baseIcon)) {
                icon.setPreferredSize(new java.awt.Dimension(ICON_SIZE, ICON_SIZE));
                icon.setHorizontalAlignment(SwingConstants.CENTER);
            }
            add(check);
            add(targetIcon);
            add(target);
            add(arrow);
            add(baseIcon);
            add(base);
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends PsdRelationshipRows.Row> list,
                PsdRelationshipRows.Row row,
                int index,
                boolean highlighted,
                boolean focused) {
            check.setSelected(!excluded.contains(row.ref()));
            targetIcon.setIcon(thumbnails.icon(row.targets(), list, index));
            target.setText(SPACE + row.target());
            baseIcon.setIcon(thumbnails.icon(row.bases(), list, index));
            base.setText(SPACE + row.base() + row.detail(notes, i18n));
            setOpaque(highlighted);
            if (highlighted) setBackground(list.getSelectionBackground());
            var color = highlighted ? list.getSelectionForeground() : list.getForeground();
            target.setForeground(color);
            arrow.setForeground(color);
            base.setForeground(color);
            return this;
        }
    }
}
