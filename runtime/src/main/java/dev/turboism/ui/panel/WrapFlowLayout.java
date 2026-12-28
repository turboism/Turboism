package dev.turboism.ui.panel;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/**
 * Computes wrapped multi-row preferred sizes so flowing controls never clip inside BorderLayout or BoxLayout parents.
 */
public final class WrapFlowLayout extends FlowLayout {

    private static final int EDGE_GAP_MULTIPLIER = 2;
    private static final int SCROLLPANE_WIDTH_SAFETY_MARGIN = 1;

    /**
     * Creates a new {@code WrapFlowLayout} instance.
     *
     * @param align the align
     * @param hgap the hgap
     * @param vgap the vgap
     */
    public WrapFlowLayout(final int align, final int hgap, final int vgap) {
        super(align, hgap, vgap);
    }

    @Override
    public Dimension preferredLayoutSize(final Container target) {
        return layoutSize(target, true);
    }

    @Override
    public Dimension minimumLayoutSize(final Container target) {
        final Dimension minimum = layoutSize(target, false);
        minimum.width -= (getHgap() + SCROLLPANE_WIDTH_SAFETY_MARGIN);
        return minimum;
    }

    private Dimension layoutSize(final Container target, final boolean preferred) {
        synchronized (target.getTreeLock()) {
            final int targetWidth = resolveTargetWidth(target);
            final int hgap = getHgap();
            final int vgap = getVgap();
            final Insets insets = target.getInsets();
            final int horizontalInsetsAndGap = insets.left + insets.right + (hgap * EDGE_GAP_MULTIPLIER);
            final int maxWidth =
                    targetWidth > horizontalInsetsAndGap ? targetWidth - horizontalInsetsAndGap : Integer.MAX_VALUE;

            final Dimension size = new Dimension(0, 0);
            int rowWidth = 0;
            int rowHeight = 0;

            final int memberCount = target.getComponentCount();
            for (int i = 0; i < memberCount; i++) {
                final Component member = target.getComponent(i);
                if (!member.isVisible()) {
                    continue;
                }
                final Dimension memberSize = preferred ? member.getPreferredSize() : member.getMinimumSize();
                // Match FlowLayout.layoutContainer's exact line-break predicate so preferred height
                // never reserves a phantom blank row when all controls fit on one line.
                if (rowWidth > 0 && rowWidth + memberSize.width > maxWidth) {
                    appendRow(size, rowWidth, rowHeight);
                    rowWidth = 0;
                    rowHeight = 0;
                }
                if (rowWidth != 0) {
                    rowWidth += hgap;
                }
                rowWidth += memberSize.width;
                rowHeight = Math.max(rowHeight, memberSize.height);
            }
            appendRow(size, rowWidth, rowHeight);

            size.width += horizontalInsetsAndGap;
            size.height += insets.top + insets.bottom + (vgap * EDGE_GAP_MULTIPLIER);

            final Container scrollPane = SwingUtilities.getAncestorOfClass(JScrollPane.class, target);
            if (scrollPane != null && target.isValid()) {
                size.width -= (hgap + SCROLLPANE_WIDTH_SAFETY_MARGIN);
            }
            return size;
        }
    }

    private static int resolveTargetWidth(final Container target) {
        int horizontalInsets = 0;
        Container current = target.getParent();
        while (current != null) {
            final Insets insets = current.getInsets();
            horizontalInsets += insets.left + insets.right;
            final int currentWidth = current.getSize().width;
            if (currentWidth > 0) {
                final int availableWidth = currentWidth - horizontalInsets;
                if (availableWidth > 0) {
                    return availableWidth;
                }
            }
            current = current.getParent();
        }
        final int ownWidth = target.getSize().width;
        return ownWidth > 0 ? ownWidth : Integer.MAX_VALUE;
    }

    private void appendRow(final Dimension size, final int rowWidth, final int rowHeight) {
        size.width = Math.max(size.width, rowWidth);
        if (size.height > 0) {
            size.height += getVgap();
        }
        size.height += rowHeight;
    }
}
