package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;

/**
 * Row renderer for flat {@link CommandMatcher.Match} lists: localized name on the left,
 * command id right-aligned, using {@code List.selectionForeground} on selected rows and
 * contrast-verified highlight tokens across dark and light themes.
 */
final class PaletteMatchRenderer extends JPanel implements ListCellRenderer<CommandMatcher.Match> {

    private final JLabel pinIndicator = new JLabel();
    private final JLabel name = new JLabel();
    private final JLabel id = new JLabel();
    private final Component shortcutSpacer = Box.createHorizontalStrut(8);
    private final JLabel shortcutBadge = new JLabel();

    PaletteMatchRenderer() {
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setOpaque(true);
        pinIndicator.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        pinIndicator.setVisible(false);
        id.setHorizontalAlignment(JLabel.RIGHT);
        final Font idFont = id.getFont().deriveFont(Math.max(10f, id.getFont().getSize() - 1f));
        id.setFont(idFont);
        shortcutBadge.setHorizontalAlignment(SwingConstants.CENTER);
        shortcutBadge.setOpaque(true);
        shortcutBadge.setFont(idFont.deriveFont(Font.BOLD, Math.max(10f, idFont.getSize() - 1f)));
        shortcutBadge.setVisible(false);
        shortcutSpacer.setVisible(false);
        add(pinIndicator);
        add(name);
        add(Box.createHorizontalGlue());
        add(Box.createHorizontalStrut(12));
        add(id);
        add(shortcutSpacer);
        add(shortcutBadge);
        setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
    }

    @Override
    public Component getListCellRendererComponent(
            final JList<? extends CommandMatcher.Match> list,
            final CommandMatcher.Match value,
            final int index,
            final boolean selected,
            final boolean focused) {
        applyMatch(value, selected, false);
        return this;
    }

    void applyMatch(final CommandMatcher.Match value, final boolean selected) {
        applyMatch(value, selected, false);
    }

    void applyMatch(final CommandMatcher.Match value, final boolean selected, final boolean pinned) {
        final Color background = selected
                ? PaletteDialogWidgets.color("List.selectionBackground", new Color(0x2563EB))
                : PaletteDialogWidgets.color("List.background", Color.WHITE);
        final Color foreground = selected
                ? PaletteDialogWidgets.color("List.selectionForeground", Color.WHITE)
                : PaletteDialogWidgets.color("List.foreground", Color.BLACK);
        final Color secondary = PaletteColors.secondaryForeground(background, foreground, selected);
        final Color highlight = PaletteColors.highlightColor(background, foreground, selected);
        final String highlightHex = PaletteColors.toHex(highlight);

        setBackground(background);
        pinIndicator.setVisible(pinned);
        pinIndicator.setIcon(pinned ? PaletteIcons.pin(highlight) : null);
        name.setForeground(foreground);
        id.setForeground(secondary);
        name.setText(markup(value.entry().name(), value.nameHits(), highlightHex));
        id.setText(markup(value.entry().secondaryText(), value.idHits(), highlightHex));

        final String shortcut = value.entry().shortcut();
        final boolean hasShortcut = shortcut != null && !shortcut.isBlank();
        shortcutSpacer.setVisible(hasShortcut);
        shortcutBadge.setVisible(hasShortcut);
        if (hasShortcut) {
            final Color badgeBg = PaletteColors.badgeBackground(background, foreground, selected);
            final Color badgeBorder = PaletteColors.badgeBorder(background, foreground, selected);
            final Color badgeFg = PaletteColors.badgeForeground(badgeBg, foreground, selected);
            shortcutBadge.setBackground(badgeBg);
            shortcutBadge.setForeground(badgeFg);
            shortcutBadge.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(badgeBorder, 1), BorderFactory.createEmptyBorder(1, 5, 1, 5)));
            shortcutBadge.setText(shortcut);
        } else {
            shortcutBadge.setText("");
        }
    }

    Color renderedNameForeground() {
        return name.getForeground();
    }

    Color renderedBackground() {
        return getBackground();
    }

    String renderedNameText() {
        return name.getText();
    }

    boolean isPinIndicatorVisible() {
        return pinIndicator.isVisible();
    }

    boolean isShortcutBadgeVisible() {
        return shortcutBadge.isVisible();
    }

    String renderedShortcutText() {
        return shortcutBadge.getText();
    }

    Color renderedShortcutForeground() {
        return shortcutBadge.getForeground();
    }

    Color renderedShortcutBackground() {
        return shortcutBadge.getBackground();
    }

    /**
     * Wraps matched characters in a bold, contrast-verified font tag. Normal text carries
     * no color tag so it keeps the label foreground.
     */
    static String markup(final String text, final int[] hits, final String highlightHex) {
        if (hits.length == 0) {
            return "<html>" + escape(text) + "</html>";
        }
        final boolean[] marked = new boolean[text.length()];
        for (final int hit : hits) {
            if (hit >= 0 && hit < marked.length) {
                marked[hit] = true;
            }
        }
        final StringBuilder html = new StringBuilder("<html>");
        boolean open = false;
        for (int index = 0; index < text.length(); index++) {
            if (marked[index] && !open) {
                html.append("<b><font color='").append(highlightHex).append("'>");
                open = true;
            } else if (!marked[index] && open) {
                html.append("</font></b>");
                open = false;
            }
            html.append(escape(text.charAt(index)));
        }
        if (open) {
            html.append("</font></b>");
        }
        return html.append("</html>").toString();
    }

    private static String escape(final String text) {
        final StringBuilder out = new StringBuilder(text.length() + 8);
        for (int index = 0; index < text.length(); index++) {
            out.append(escape(text.charAt(index)));
        }
        return out.toString();
    }

    private static String escape(final char character) {
        return switch (character) {
            case '&' -> "&amp;";
            case '<' -> "&lt;";
            case '>' -> "&gt;";
            default -> String.valueOf(character);
        };
    }
}
