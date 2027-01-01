package dev.turboism.plugin.commandpalette.ui;

import java.awt.CardLayout;
import java.awt.Dimension;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/**
 * Event-driven relayout coalescer for {@link CommandPaletteDialog}.
 *
 * <p>Coalesces multiple query updates within the same EDT turn via {@link SwingUtilities#invokeLater}
 * and skips redundant {@link JDialog#pack()} / {@link JDialog#setSize(int, int)} calls whenever the
 * center height, error-banner visibility, and dialog width have not changed.
 */
final class PaletteRelayoutController {

    private final JDialog dialog;
    private final JPanel errorBanner;
    private final CardLayout centerLayout;
    private final JPanel centerPanel;
    private final PaletteListModel model;
    private final JList<PaletteRow> list;
    private final JScrollPane listScroll;
    private final String cardList;
    private final String cardEmpty;
    private final int dialogWidth;
    private final int emptyStateHeight;
    private final int maxVisibleRows;
    private final int rowHeight;

    private boolean relayoutPending;
    private int lastPackedCenterHeight = -1;
    private boolean lastPackedErrorBannerVisible;
    private int lastPackedWidth = -1;
    private int packCountForTest;
    private Runnable onRelayoutForTest;

    PaletteRelayoutController(
            final JDialog dialog,
            final JPanel errorBanner,
            final CardLayout centerLayout,
            final JPanel centerPanel,
            final PaletteListModel model,
            final JList<PaletteRow> list,
            final JScrollPane listScroll,
            final String cardList,
            final String cardEmpty,
            final int dialogWidth,
            final int emptyStateHeight,
            final int maxVisibleRows,
            final int rowHeight) {
        this.dialog = Objects.requireNonNull(dialog, "dialog");
        this.errorBanner = Objects.requireNonNull(errorBanner, "errorBanner");
        this.centerLayout = Objects.requireNonNull(centerLayout, "centerLayout");
        this.centerPanel = Objects.requireNonNull(centerPanel, "centerPanel");
        this.model = Objects.requireNonNull(model, "model");
        this.list = Objects.requireNonNull(list, "list");
        this.listScroll = Objects.requireNonNull(listScroll, "listScroll");
        this.cardList = Objects.requireNonNull(cardList, "cardList");
        this.cardEmpty = Objects.requireNonNull(cardEmpty, "cardEmpty");
        this.dialogWidth = dialogWidth;
        this.emptyStateHeight = emptyStateHeight;
        this.maxVisibleRows = maxVisibleRows;
        this.rowHeight = rowHeight;
    }

    void requestRelayout(final BooleanSupplier isActive) {
        if (relayoutPending || !isActive.getAsBoolean()) {
            return;
        }
        relayoutPending = true;
        SwingUtilities.invokeLater(() -> {
            if (!relayoutPending) {
                return;
            }
            relayoutPending = false;
            relayout(isActive.getAsBoolean());
        });
    }

    void relayout(final boolean active) {
        if (!active) {
            return;
        }
        final int centerHeight;
        if (model.isEmpty()) {
            centerLayout.show(centerPanel, cardEmpty);
            centerHeight = emptyStateHeight;
            centerPanel.setPreferredSize(new Dimension(dialogWidth - 2, centerHeight));
        } else {
            centerLayout.show(centerPanel, cardList);
            final int visibleRows = Math.min(model.getSize(), maxVisibleRows);
            list.setVisibleRowCount(visibleRows);
            centerHeight = visibleRows * rowHeight + listScroll.getInsets().top + listScroll.getInsets().bottom;
            listScroll.setPreferredSize(new Dimension(dialogWidth - 2, centerHeight));
            centerPanel.setPreferredSize(new Dimension(dialogWidth - 2, centerHeight));
        }
        final boolean bannerVisible = errorBanner.isVisible();
        final int currentWidth = Math.max(dialog.getWidth(), dialogWidth);
        if (centerHeight == lastPackedCenterHeight
                && bannerVisible == lastPackedErrorBannerVisible
                && currentWidth == lastPackedWidth) {
            centerPanel.revalidate();
            notifyRelayoutForTest();
            return;
        }
        dialog.pack();
        packCountForTest++;
        final int packedWidth = Math.max(dialog.getWidth(), dialogWidth);
        dialog.setSize(packedWidth, dialog.getHeight());
        lastPackedCenterHeight = centerHeight;
        lastPackedErrorBannerVisible = bannerVisible;
        lastPackedWidth = packedWidth;
        notifyRelayoutForTest();
    }

    void cancelPending() {
        relayoutPending = false;
    }

    void reset() {
        relayoutPending = false;
        lastPackedCenterHeight = -1;
        lastPackedErrorBannerVisible = false;
        lastPackedWidth = -1;
    }

    int packCountForTest() {
        return packCountForTest;
    }

    void setOnRelayoutForTest(final Runnable listener) {
        onRelayoutForTest = listener;
    }

    private void notifyRelayoutForTest() {
        final Runnable listener = onRelayoutForTest;
        if (listener != null) {
            listener.run();
        }
    }
}
