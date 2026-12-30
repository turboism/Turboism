package dev.turboism.plugin.acp.ui.controls;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicMenuItemUI;

/** Measurement and custom painting for themed ACP popup menu items. */
public final class AcpThemedMenuItemPainter {

    /** Minimum popup width in pixels. */
    public static final int MIN_POPUP_WIDTH = 196;
    /** Maximum popup width in pixels. */
    public static final int MAX_POPUP_WIDTH = 380;
    /** Inner popup padding inset in pixels. */
    public static final int POPUP_INSET = 4;
    /** Row height of a themed menu item in pixels. */
    public static final int MENU_ITEM_HEIGHT = 30;
    /** Horizontal padding inside a themed menu item in pixels. */
    public static final int MENU_ITEM_H_PAD = 10;

    private static final int MENU_ITEM_ICON_GAP = 8;
    private static final int MENU_ITEM_SECONDARY_GAP = 8;
    private static final int MENU_ITEM_CHECK_WIDTH = 18;
    private static final int MIN_SECONDARY_RENDER_WIDTH = 36;
    private static final float SECONDARY_FONT_DELTA = 0.5F;
    private static final int MENU_CORNER_ARC = 8;
    private static final int SELECTED_ALPHA = 28;
    private static final String SELECTED_MARK = "✓";
    private static final String ELLIPSIS = "…";

    private AcpThemedMenuItemPainter() {}

    /**
     * Installs custom mouse, hover, tooltip, and UI behavior on a themed menu item.
     *
     * @param item menu item to configure
     * @param label primary label text
     * @param secondaryText optional secondary description text
     * @param icon optional leading icon
     * @param onHoverHighlight optional callback invoked on mouse hover
     * @param onActivate callback invoked when clicked
     * @param onAction callback invoked on Swing action events
     */
    public static void installMenuItemBehavior(
            final JMenuItem item,
            final String label,
            final String secondaryText,
            final Icon icon,
            final Runnable onHoverHighlight,
            final Runnable onActivate,
            final Runnable onAction) {
        item.setUI(new BasicMenuItemUI() {
            @Override
            protected void installListeners() {
                // Bypass MenuSelectionManager drag/arm tracking so scrollable popups and mouse
                // movement across search/scrollbar regions never dismiss or drop clicks.
            }

            @Override
            protected void uninstallListeners() {}
        });
        item.putClientProperty("html.disable", true);
        item.setIcon(icon);
        item.setOpaque(false);
        item.setFocusable(false);
        item.setBorder(BorderFactory.createEmptyBorder(0, MENU_ITEM_H_PAD, 0, MENU_ITEM_H_PAD));
        item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        item.setRolloverEnabled(true);
        item.setToolTipText(secondaryText.isEmpty() ? label : label + " · " + secondaryText);
        item.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(final MouseEvent event) {
                if (item.isEnabled() && onHoverHighlight != null) {
                    onHoverHighlight.run();
                }
                item.getModel().setRollover(true);
                item.repaint();
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                item.getModel().setRollover(false);
                item.repaint();
            }

            @Override
            public void mousePressed(final MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && item.isEnabled()) {
                    item.getModel().setPressed(true);
                    item.repaint();
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                final boolean wasPressed = item.getModel().isPressed();
                item.getModel().setPressed(false);
                if (wasPressed && item.isEnabled() && item.contains(event.getPoint())) {
                    onActivate.run();
                } else {
                    item.repaint();
                }
            }
        });
        item.addActionListener(ignored -> onAction.run());
    }

    /**
     * Computes the preferred size of a themed menu item clamped within popup bounds.
     *
     * @param item menu item to measure
     * @param selectedChoice whether the item is currently selected
     * @param secondaryText optional secondary text
     * @return preferred item dimension
     */
    public static Dimension preferredSize(
            final JMenuItem item, final boolean selectedChoice, final String secondaryText) {
        final Font baseFont = item.getFont();
        final Font primaryFont = baseFont.deriveFont(selectedChoice ? Font.BOLD : Font.PLAIN);
        final FontMetrics primaryMetrics = item.getFontMetrics(primaryFont);
        final int iconWidth = item.getIcon() == null ? 0 : item.getIcon().getIconWidth() + MENU_ITEM_ICON_GAP;
        final int primaryWidth = primaryMetrics.stringWidth(Objects.requireNonNullElse(item.getText(), ""));
        int secondaryWidth = 0;
        if (!secondaryText.isEmpty()) {
            final Font secFont =
                    baseFont.deriveFont(Font.PLAIN, Math.max(11F, baseFont.getSize2D() - SECONDARY_FONT_DELTA));
            secondaryWidth =
                    MENU_ITEM_SECONDARY_GAP + item.getFontMetrics(secFont).stringWidth(secondaryText);
        }
        final int totalWidth = Math.min(
                MAX_POPUP_WIDTH - 2 * POPUP_INSET,
                Math.max(
                        MIN_POPUP_WIDTH - 2 * POPUP_INSET,
                        2 * MENU_ITEM_H_PAD + iconWidth + primaryWidth + secondaryWidth + MENU_ITEM_CHECK_WIDTH));
        return new Dimension(totalWidth, MENU_ITEM_HEIGHT);
    }

    /**
     * Paints a themed menu item including hover/selection pill, icon, truncated labels, and checkmark.
     *
     * @param graphics target graphics context
     * @param item menu item being painted
     * @param palette dynamic theme color palette
     * @param selectedChoice whether the item represents the active selection
     * @param secondaryText optional secondary label text
     * @param keyboardHighlighted whether keyboard navigation highlights this item
     * @param containerPaintsHighlight whether the parent container paints the hover pill
     * @param staggerAlpha entrance animation opacity multiplier in {@code [0, 1]}
     */
    public static void paint(
            final Graphics graphics,
            final JMenuItem item,
            final AcpThemePalette palette,
            final boolean selectedChoice,
            final String secondaryText,
            final boolean keyboardHighlighted,
            final boolean containerPaintsHighlight,
            final float staggerAlpha) {
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            if (staggerAlpha < 1.0F) {
                final Composite existing = g.getComposite();
                final float baseAlpha = existing instanceof AlphaComposite ac ? ac.getAlpha() : 1.0F;
                g.setComposite(AlphaComposite.SrcOver.derive(baseAlpha * staggerAlpha));
            }
            final boolean hovered = item.isArmed() || item.getModel().isRollover() || keyboardHighlighted;
            if (hovered && item.isEnabled() && !containerPaintsHighlight) {
                g.setColor(AcpThemePalette.withAlpha(palette.accent(), AcpThemedComponentUIs.HOVER_ALPHA));
                g.fillRoundRect(0, 1, item.getWidth(), item.getHeight() - 2, MENU_CORNER_ARC, MENU_CORNER_ARC);
            } else if (selectedChoice && (!hovered || !item.isEnabled())) {
                g.setColor(AcpThemePalette.withAlpha(palette.accent(), SELECTED_ALPHA));
                g.fillRoundRect(0, 1, item.getWidth(), item.getHeight() - 2, MENU_CORNER_ARC, MENU_CORNER_ARC);
            }
            int x = MENU_ITEM_H_PAD;
            final Icon icon = item.getIcon();
            if (icon != null) {
                item.setForeground(item.isEnabled() ? palette.foreground() : palette.muted());
                icon.paintIcon(item, g, x, (item.getHeight() - icon.getIconHeight()) / 2);
                x += icon.getIconWidth() + MENU_ITEM_ICON_GAP;
            }
            final Font baseFont = item.getFont();
            final Font primaryFont = baseFont.deriveFont(selectedChoice ? Font.BOLD : Font.PLAIN);
            g.setFont(primaryFont);
            final FontMetrics primaryMetrics = g.getFontMetrics();
            final int rightLimit = item.getWidth() - MENU_ITEM_H_PAD - (selectedChoice ? MENU_ITEM_CHECK_WIDTH : 0);
            final int availableWidth = Math.max(24, rightLimit - x);
            final String rawPrimary = Objects.requireNonNullElse(item.getText(), "");
            final int fullPrimaryWidth = primaryMetrics.stringWidth(rawPrimary);
            final int primaryMaxWidth = !secondaryText.isEmpty()
                            && availableWidth > fullPrimaryWidth + MENU_ITEM_SECONDARY_GAP + MIN_SECONDARY_RENDER_WIDTH
                    ? fullPrimaryWidth
                    : (!secondaryText.isEmpty() && availableWidth > 140
                            ? Math.min(fullPrimaryWidth, availableWidth - MENU_ITEM_SECONDARY_GAP - 56)
                            : availableWidth);
            final String renderedPrimary = truncateEnd(rawPrimary, primaryMetrics, primaryMaxWidth);
            g.setColor(item.isEnabled() ? palette.foreground() : palette.muted());
            final int baseline = (item.getHeight() - primaryMetrics.getHeight()) / 2 + primaryMetrics.getAscent();
            g.drawString(renderedPrimary, x, baseline);

            final int afterPrimaryX = x + primaryMetrics.stringWidth(renderedPrimary) + MENU_ITEM_SECONDARY_GAP;
            if (!secondaryText.isEmpty() && rightLimit - afterPrimaryX >= MIN_SECONDARY_RENDER_WIDTH) {
                final Font secFont =
                        baseFont.deriveFont(Font.PLAIN, Math.max(11F, baseFont.getSize2D() - SECONDARY_FONT_DELTA));
                g.setFont(secFont);
                final FontMetrics secMetrics = g.getFontMetrics();
                final String renderedSecondary = truncateEnd(secondaryText, secMetrics, rightLimit - afterPrimaryX);
                g.setColor(palette.muted());
                g.drawString(renderedSecondary, afterPrimaryX, baseline);
                g.setFont(primaryFont);
            }

            if (selectedChoice) {
                g.setColor(palette.accent());
                final int checkX = item.getWidth() - MENU_ITEM_H_PAD - primaryMetrics.stringWidth(SELECTED_MARK);
                g.drawString(SELECTED_MARK, checkX, baseline);
            }
        } finally {
            g.dispose();
        }
    }

    /**
     * Truncates text at code-point boundaries with a trailing ellipsis to fit within {@code maxWidth}.
     *
     * @param text source text
     * @param metrics font metrics used for width measurement
     * @param maxWidth maximum allowed width in pixels
     * @return original or truncated text
     */
    public static String truncateEnd(final String text, final FontMetrics metrics, final int maxWidth) {
        if (metrics.stringWidth(text) <= maxWidth) return text;
        final int ellipsisWidth = metrics.stringWidth(ELLIPSIS);
        if (maxWidth <= ellipsisWidth) return ELLIPSIS;
        int end = text.length();
        while (end > 0 && metrics.stringWidth(text.substring(0, end)) + ellipsisWidth > maxWidth) {
            end = Character.offsetByCodePoints(text, end, -1);
        }
        return text.substring(0, end) + ELLIPSIS;
    }
}
